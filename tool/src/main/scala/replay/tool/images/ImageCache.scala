package replay.tool.images

import cats.effect.kernel.{Outcome, Poll}
import cats.effect.std.Mutex
import cats.effect.{Deferred, IO, Ref, Resource}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.tool.images.ImageCache.{Pull, State}
import replay.tool.settings.ImageCacheSettings

import java.nio.file.Path

/** The pulled images of this instance, on its own disk. An image is pulled once however many ask for it at the same
  * time, is kept while anyone uses it, and goes when the cache is over its size and nobody has used it for longest.
  *
  * @param disk
  *   held while images are renamed into or out of the cache, so the index and the folder change together
  */
final class ImageCache private (
    folder: CacheFolder,
    limit: Long,
    pull: Pull,
    state: Ref[IO, State],
    disk: Mutex[IO]
):

  private val logger = Slf4jLogger.getLogger[IO]

  /** The image's folder, pulled first when the cache does not hold it. The folder stays for as long as the resource is
    * held.
    */
  def use(pin: ImagePin): Resource[IO, Either[ImageFailure, ImageFolder]] =
    Digest.parse(pin.digest) match
      case None => Resource.pure(Left(ImageFailure.UnknownImage))
      case Some(image) =>
        Resource
          .makeFull[IO, Either[ImageFailure, Unit]](lease(image, _))(leased => release(image).whenA(leased.isRight))
          .evalMap(_.flatTraverse(_ => ImageFolder.read(folder.of(image))))

  /** The image's folder for a user that has no answer to a missing image: it fails with the failure's own words, which
    * repeat nothing the registry sent.
    */
  def folder(pin: ImagePin): Resource[IO, Path] =
    use(pin).evalMap(found =>
      IO.fromEither(found.bimap(failure => IllegalStateException(s"no image: $failure"), _.path))
    )

  private def lease(image: Digest, poll: Poll[IO]): IO[Either[ImageFailure, Unit]] =
    IO.deferred[Option[ImageFailure]]
      .flatMap: ended =>
        state.modify: current =>
          current.index.leased(image) match
            case Some(leased) => (current.copy(index = leased), IO.pure(Right(())))
            case None =>
              current.pulls.get(image) match
                case Some(pullOfAnother) => (current, poll(pullOfAnother.get).flatMap(shared(image, poll)))
                case None => (current.copy(pulls = current.pulls.updated(image, ended)), pulled(image, poll, ended))
      .flatten

  /** What one who waited for another's pull gets: the same failure, or a look at what the cache holds now. */
  private def shared(image: Digest, poll: Poll[IO])(ended: Option[ImageFailure]): IO[Either[ImageFailure, Unit]] =
    ended.fold(lease(image, poll))(failure => IO.pure(Left(failure)))

  private def pulled(
      image: Digest,
      poll: Poll[IO],
      ended: Deferred[IO, Option[ImageFailure]]
  ): IO[Either[ImageFailure, Unit]] =
    IO.blocking(folder.newTemporary())
      .flatMap: temporary =>
        poll(pull(image, temporary))
          .flatMap(_.traverse(_ => keep(temporary, image)))
          .guarantee(IO.blocking(folder.remove(temporary)))
      .guaranteeCase: outcome =>
        val failure = outcome match
          case Outcome.Succeeded(result) => result.map(_.left.toOption)
          case _ => IO.none
        state.update(current => current.copy(pulls = current.pulls - image)) >> failure.flatMap(ended.complete).void

  private def keep(pulled: Path, image: Digest): IO[Unit] =
    val kept = disk.lock.surround:
      IO.blocking(folder.keep(pulled, image)).flatMap(bytes => state.update(_.changed(_.added(image, bytes))))
    kept >> evict.flatMap(logger.warn("image cache over IMAGE_CACHE_SIZE with every image in use").whenA(_))

  private def release(image: Digest): IO[Unit] =
    val released = disk.lock.surround:
      IO.realTimeInstant.flatMap(now => IO.blocking(folder.markUsed(image, now))) >>
        state.update(_.changed(_.released(image)))
    released >> evict.void

  /** Removes what must go. True when the cache is over its size all the same, because every image left is in use. */
  private val evict: IO[Boolean] =
    disk.lock
      .surround:
        state
          .modify(_.evicted(limit))
          .flatMap((gone, stillOver) => IO.blocking(gone.map(folder.retire)).tupleRight(stillOver))
      .flatMap((retired, stillOver) => IO.blocking(retired.foreach(folder.remove)).as(stillOver))

object ImageCache:

  /** Fills an empty folder with the image of a digest. `ImagePull.into` is the one that does. */
  type Pull = (Digest, Path) => IO[Either[ImageFailure, Unit]]

  /** Opens the cache on what its folder already holds: images pulled before a restart are there, and what a pull or a
    * removal left unfinished is gone.
    */
  def open(settings: ImageCacheSettings, pull: Pull): IO[ImageCache] =
    val folder = CacheFolder(settings.folder)
    for
      found <- IO.blocking(folder.recover())
      state <- IO.ref(State(CacheIndex.restored(found), Map.empty))
      disk <- Mutex[IO]
    yield new ImageCache(folder, settings.size.toBytes, pull, state, disk)

  /** @param pulls
    *   the pulls under way, each with what ends it: a failure, or nothing when there is something new to look at
    */
  private final case class State(index: CacheIndex, pulls: Map[Digest, Deferred[IO, Option[ImageFailure]]]):

    def changed(change: CacheIndex => CacheIndex): State = copy(index = change(index))

    def evicted(limit: Long): (State, (List[Digest], Boolean)) =
      val (rest, gone) = index.evicted(limit)
      (copy(index = rest), (gone, rest.bytes > limit))
