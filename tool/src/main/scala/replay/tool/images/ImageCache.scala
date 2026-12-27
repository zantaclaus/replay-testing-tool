package replay.tool.images

import cats.effect.kernel.{Outcome, Poll}
import cats.effect.std.Mutex
import cats.effect.{Deferred, IO, Ref, Resource}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.Digest
import replay.tool.images.CacheIndex.Gone
import replay.tool.images.ImageCache.{Pull, State}
import replay.tool.images.ImageFailure.RegistryFailed
import replay.tool.settings.ImageCacheSettings

import java.io.IOException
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
    Resource.makeFull[IO, Either[ImageFailure, ImageFolder]](opened(pin.digest, _, mayPullAgain = true)): opened =>
      release(pin.digest).whenA(opened.isRight)

  /** The image's folder for a user that has no answer to a missing image: it fails with the failure's own words, which
    * repeat nothing the registry sent.
    */
  def folder(pin: ImagePin): Resource[IO, ImageFolder] =
    use(pin).evalMap(found => IO.fromEither(found.leftMap(failure => IllegalStateException(s"no image: $failure"))))

  /** Leases the image and reads its folder. The folder read when the image was pulled, so one that does not was damaged
    * on this disk since: it goes, and the image is pulled once more.
    */
  private def opened(image: Digest, poll: Poll[IO], mayPullAgain: Boolean): IO[Either[ImageFailure, ImageFolder]] =
    lease(image, poll).flatMap:
      case Left(failure) => IO.pure(Left(failure))
      case Right(_) =>
        ImageFolder
          .read(folder.of(image))
          .flatMap:
            case Right(read) => IO.pure(Right(read))
            case Left(_) =>
              (logger.warn("an image in the cache does not read") >> discard(image)).flatMap: gone =>
                if gone && mayPullAgain then opened(image, poll, mayPullAgain = false)
                else IO.pure(Left(RegistryFailed(RegistryFault.FolderUnreadable)))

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
    pulledIntoCache(image, poll)
      .flatMap:
        case notStored @ Left(RegistryFailed(RegistryFault.NotStored(_))) =>
          logger.warn("the disk did not take an image: every image not in use is removed") >>
            evictDownTo(0).ifM(pulledIntoCache(image, poll), IO.pure(notStored))
        case result => IO.pure(result)
      .guaranteeCase: outcome =>
        val failure = outcome match
          case Outcome.Succeeded(result) => result.map(_.left.toOption)
          case _ => IO.none
        state.update(current => current.copy(pulls = current.pulls - image)) >> failure.flatMap(ended.complete).void

  private def pulledIntoCache(image: Digest, poll: Poll[IO]): IO[Either[ImageFailure, Unit]] =
    IO.blocking(folder.newTemporary())
      .flatMap: temporary =>
        poll(pull(image, temporary))
          .flatMap(_.traverse(_ => keep(temporary, image)))
          .guarantee(IO.blocking(folder.remove(temporary)))
      .recover:
        case thrown: IOException => Left(RegistryFailed(RegistryFault.NotStored(thrown.getClass.getName)))

  private def keep(pulled: Path, image: Digest): IO[Unit] =
    val kept = disk.lock.surround:
      IO.blocking(folder.keep(pulled, image)).flatMap(bytes => state.update(_.changed(_.added(image, bytes))))
    kept >> evictDownTo(limit) >> state.get.flatMap: now =>
      logger.warn("image cache over IMAGE_CACHE_SIZE with every image in use").whenA(now.index.bytes > limit)

  /** An image that cannot be marked as used is given up all the same, or nothing could ever remove it. */
  private def release(image: Digest): IO[Unit] =
    val marked = IO.realTimeInstant.flatMap(now => IO.blocking(folder.markUsed(image, now)))
    val released = disk.lock.surround:
      marked.handleErrorWith(refused("mark an image as used", _)) >> state.update(_.changed(_.released(image)))
    released >> evictDownTo(limit).void

  /** Gives up the lease of an image that does not read. True when the image went too, because nobody else uses it. */
  private def discard(image: Digest): IO[Boolean] = removed(_.discarded(image).map(_.toList))

  /** Removes images nobody uses, the one used longest ago first, until the rest take no more than `bytes`. True when
    * any went.
    */
  private def evictDownTo(bytes: Long): IO[Boolean] = removed(_.evicted(bytes))

  /** Removes the images that `change` takes out of the index. True when any went. */
  private def removed(change: CacheIndex => (CacheIndex, List[Gone])): IO[Boolean] =
    disk.lock
      .surround(state.modify(_.removing(change)).flatMap(_.traverseFilter(retired)))
      .flatTap(_.traverse_(path => IO.blocking(folder.remove(path)).handleErrorWith(refused("delete an image", _))))
      .map(_.nonEmpty)

  /** Takes the image out of the folder. One the disk does not let go is put back in the index: left out of it, its
    * folder would be in the way of every later pull of the image.
    */
  private def retired(gone: Gone): IO[Option[Path]] =
    IO.blocking(folder.retire(gone.image))
      .map(_.some)
      .handleErrorWith: error =>
        refused("remove an image", error) >> state.update(_.changed(_.putBack(gone))).as(None)

  private def refused(what: String, error: Throwable): IO[Unit] =
    logger.warn(s"the image cache could not $what: ${error.getClass.getName}")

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

    def removing(change: CacheIndex => (CacheIndex, List[Gone])): (State, List[Gone]) =
      val (rest, gone) = change(index)
      (copy(index = rest), gone)
