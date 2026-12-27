package replay.tool.images

import cats.data.EitherT
import cats.effect.{IO, Ref}
import io.circe.parser.decode
import replay.domain.{Commit, Digest, ImageManifest, PullRequest}
import replay.tool.images.ImageFailure.{AmbiguousCommit, NotAReplayImage, RegistryFailed, UnknownImage}
import replay.tool.images.ImageReference.{CommitPrefix, Pinned, Tag}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import scala.collection.immutable.VectorMap

/** What the registry says about its images, read from the first layer alone: no jar and no source is downloaded, and no
  * code of an image runs. A first layer never changes, so the ones read are remembered by the digest of their image.
  */
final class Images private (registry: Registry, known: Ref[IO, VectorMap[Digest, ImageManifest]]):

  /** The image a reference names now, with the pin that goes on naming it. */
  def image(reference: ImageReference): IO[Either[ImageFailure, Image]] = reference match
    // A whole commit is the tag itself. The tag list grows with every push, so it is read for a prefix alone.
    case CommitPrefix(hex) if Commit.parse(hex).isDefined => described(hex, tag = None)
    case CommitPrefix(hex) =>
      val found =
        for
          tags <- EitherT(registry.tags)
          commit <- EitherT.fromEither[IO](Images.onlyCommit(tags, hex))
          image <- EitherT(described(commit, tag = None))
        yield image
      found.value
    case Tag(pullRequest) => described(pullRequest.tag, Some(pullRequest.tag))
    case Pinned(pin) => EitherT(described(pin.digest.text, tag = None)).ensure(UnknownImage)(_.pin == pin).value

  /** The pull request images, newest first. Of a repository with more pull requests than are worth showing, only those
    * with the highest numbers are read. A tag that does not name a replay image is left out.
    */
  val list: IO[Either[ImageFailure, ImageList]] =
    EitherT(registry.tags)
      .map(_.flatMap(PullRequest.ofTag).sortBy(-_.number).take(Images.listed))
      .semiflatMap(IO.parTraverseN(Images.readsAtOnce)(_)(pullRequest => image(Tag(pullRequest))))
      .subflatMap: read =>
        val failed = read.collectFirst { case Left(failure) if !Images.notAnImage(failure) => failure }
        val images = read.collect { case Right(image) => image }.sortBy(_.builtAt)(Ordering[Instant].reverse)
        failed.toLeft(ImageList(images))
      .value

  val latest: IO[Either[ImageFailure, Image]] =
    list.map(_.flatMap(_.images.headOption.toRight(UnknownImage)))

  private def described(reference: String, tag: Option[String]): IO[Either[ImageFailure, Image]] =
    val read =
      for
        layers <- EitherT(registry.manifest(reference))
        manifest <- EitherT(firstLayer(layers))
      yield Image(
        ImagePin(manifest.commit, layers.digest),
        tag,
        manifest.builtAt,
        manifest.adapterApi,
        manifest.handlers.map(_.name)
      )
    read.value

  private def firstLayer(layers: ImageLayers): IO[Either[ImageFailure, ImageManifest]] =
    known.get
      .map(_.get(layers.digest))
      .flatMap:
        case Some(manifest) => IO.pure(Right(manifest))
        case None => EitherT(download(layers.manifest)).semiflatTap(remember(layers.digest, _)).value

  private def download(layer: Layer): IO[Either[ImageFailure, ImageManifest]] =
    if layer.size > Images.firstLayerLimit then IO.pure(Left(NotAReplayImage))
    else registry.blob(layer)(_.take(layer.size).compile.to(Array).map(Images.manifestIn(layer, _)))

  private def remember(image: Digest, manifest: ImageManifest): IO[Unit] =
    known.update(_.updated(image, manifest).takeRight(Images.remembered))

object Images:

  def apply(registry: Registry): IO[Images] =
    IO.ref(VectorMap.empty[Digest, ImageManifest]).map(new Images(registry, _))

  private val listed = 100
  private val readsAtOnce = 8
  private val remembered = 500

  /** A first layer holds one small JSON file. Anything larger is not one and is not read into memory. */
  private val firstLayerLimit = 1024 * 1024

  private def onlyCommit(tags: List[String], prefix: String): Either[ImageFailure, String] =
    tags.filter(tag => tag.startsWith(prefix) && Commit.parse(tag).isDefined) match
      case List(only) => Right(only)
      case Nil => Left(UnknownImage)
      case _ => Left(AmbiguousCommit)

  /** True for a tag that moved or went between listing it and reading it, or that names something else than a replay
    * image.
    */
  private def notAnImage(failure: ImageFailure): Boolean =
    failure == UnknownImage || failure == NotAReplayImage

  private def manifestIn(layer: Layer, compressed: Array[Byte]): Either[ImageFailure, ImageManifest] =
    if Digest.of(compressed) != layer.digest then Left(RegistryFailed(RegistryFault.DigestMismatch))
    else
      LayerTar
        .file(compressed, ImageManifest.fileName, firstLayerLimit)
        .flatMap(json => decode[ImageManifest](new String(json, UTF_8)).toOption)
        .toRight(NotAReplayImage)
