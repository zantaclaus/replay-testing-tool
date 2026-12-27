package replay.tool.images

import cats.data.EitherT
import cats.effect.{IO, Resource}
import cats.syntax.all.*
import fs2.Stream
import io.circe.Decoder
import io.circe.parser.decode
import org.http4s.client.Client
import org.http4s.client.middleware.FollowRedirect
import org.http4s.ember.client.EmberClientBuilder
import org.http4s.headers.{Accept, Link}
import org.http4s.implicits.*
import org.http4s.{Headers, MediaType, Request, Response, Status, Uri}
import replay.tool.images.ImageFailure.{NotAReplayImage, RegistryFailed, UnknownImage}
import replay.tool.settings.RegistrySettings

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.duration.Duration

/** The one repository of an OCI registry that holds the replay images, read over the distribution API. Every failure is
  * a value.
  *
  * @param tagsPerPage
  *   how many tags are asked for at a time
  */
final class Registry(client: Client[IO], settings: RegistrySettings, tagsPerPage: Int = 1000):

  private val root = Uri.unsafeFromString(settings.url.toString)
  private val repository = settings.repository.split('/').foldLeft(root / "v2")(_ / _)

  /** Every tag of the repository. A repository nothing was pushed to has none. */
  val tags: IO[Either[ImageFailure, List[String]]] =
    def from(page: Uri): EitherT[IO, ImageFailure, List[String]] =
      EitherT(tagPage(page)).flatMap: (tags, next) =>
        next.fold(EitherT.pure[IO, ImageFailure](tags))(link => from(root.resolve(link)).map(tags ++ _))
    from((repository / "tags" / "list").withQueryParam("n", tagsPerPage)).value.map:
      case Left(UnknownImage) => Right(Nil)
      case listed => listed

  /** Succeeds when the registry answers its version check, and fails when it does not: what a readiness probe asks.
    */
  val ping: IO[Unit] =
    inTime(get(root / "v2" / "", Registry.json)(_ => IO.pure(Right(()))))
      .flatMap(answer => IO.fromEither(answer.leftMap(failure => IllegalStateException(failure.toString))))

  /** The layers of the image a tag or a digest names. The digest is worked out from the bytes the registry sent, so it
    * names what was read whatever the registry says.
    */
  def manifest(reference: String): IO[Either[ImageFailure, ImageLayers]] =
    inTime:
      get(repository / "manifests" / reference, Registry.imageManifest):
        whole(_)(ImageLayers.read(_).toRight(NotAReplayImage))

  /** Gives `read` the compressed bytes of a layer as they arrive. No read from the registry waits longer than the
    * timeout, but the download as a whole may take as long as the layer is large.
    */
  def blob[A](layer: Layer)(read: Stream[IO, Byte] => IO[Either[ImageFailure, A]]): IO[Either[ImageFailure, A]] =
    answered(get(repository / "blobs" / layer.digest.text, Registry.layer)(response => read(response.body)))

  /** One page of tags and where the next one is. */
  private def tagPage(page: Uri): IO[Either[ImageFailure, (List[String], Option[Uri])]] =
    inTime:
      get(page, Registry.json): response =>
        val next = response.headers.get[Link].flatMap(_.values.find(_.rel.contains("next"))).map(_.uri)
        whole(response)(Registry.tagsIn(_).map((_, next)))

  private def whole[A](answer: Response[IO])(
      read: Array[Byte] => Either[ImageFailure, A]
  ): IO[Either[ImageFailure, A]] =
    SmallBody.of(answer).map(_.toRight(RegistryFailed(RegistryFault.Malformed)).flatMap(read))

  private def inTime[A](answer: IO[Either[ImageFailure, A]]): IO[Either[ImageFailure, A]] =
    answered(answer.timeout(settings.timeout))

  private def get[A](uri: Uri, accept: Accept)(
      read: Response[IO] => IO[Either[ImageFailure, A]]
  ): IO[Either[ImageFailure, A]] =
    client
      .run(Request[IO](uri = uri, headers = Headers(accept)))
      .use: response =>
        response.status match
          case Status.Ok => read(response)
          case Status.NotFound => IO.pure(Left(UnknownImage))
          case other => IO.pure(Left(RegistryFailed(RegistryFault.Status(other.code))))

  private def answered[A](answer: IO[Either[ImageFailure, A]]): IO[Either[ImageFailure, A]] =
    answer.handleError(thrown => Left(RegistryFailed(RegistryFault.Unreachable(thrown.getClass.getName))))

object Registry:

  /** An HTTP client for a registry. No read from it waits longer than the timeout. It follows a registry that keeps its
    * layers in another store, and reads as the user of the settings without telling that store who the user is.
    */
  def client(settings: RegistrySettings): Resource[IO, Client[IO]] =
    EmberClientBuilder
      .default[IO]
      .withTimeout(Duration.Inf)
      .withIdleConnectionTime(settings.timeout)
      .build
      .evalMap(Authorized(settings))
      .map(FollowRedirect(maxRedirects = 3))

  private val json = Accept(MediaType.application.json)
  private val imageManifest = Accept(
    mediaType"application/vnd.oci.image.manifest.v1+json",
    mediaType"application/vnd.docker.distribution.manifest.v2+json"
  )
  private val layer = Accept(MediaType.application.`octet-stream`)

  private final case class TagPage(tags: Option[List[String]]) derives Decoder

  /** A repository whose tags were all deleted answers with no list. */
  private def tagsIn(body: Array[Byte]): Either[ImageFailure, List[String]] =
    decode[TagPage](new String(body, UTF_8)) match
      case Right(page) => Right(page.tags.getOrElse(Nil))
      case Left(_) => Left(RegistryFailed(RegistryFault.Malformed))
