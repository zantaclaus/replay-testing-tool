package replay.tool.images

import cats.effect.std.{CountDownLatch, Supervisor}
import cats.effect.{Deferred, IO, Ref}
import cats.syntax.all.*
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.circe.syntax.*
import munit.CatsEffectSuite
import org.slf4j.LoggerFactory
import replay.domain.ImageManifest
import replay.tool.images.Fixtures.*
import replay.tool.images.ImageFailure.{RegistryFailed, UnknownImage}
import replay.tool.settings.{ByteSize, ImageCacheSettings}

import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.time.Instant
import scala.concurrent.duration.DurationInt
import scala.jdk.CollectionConverters.*

class ImageCacheSpec extends CatsEffectSuite:

  private val imageBytes = 100_000

  private val a = pinOf('a')
  private val b = pinOf('b')
  private val c = pinOf('c')

  private def pinOf(character: Char): ImagePin = ImagePin(commit(character.toString), digest(character).written)

  private def folderOf(pin: ImagePin): String = pin.digest.replace(':', '-')

  /** A cache with room for this many of the test's images. */
  private def settings(folder: Path, images: Int): ImageCacheSettings =
    ImageCacheSettings(folder, ByteSize.parse((images * imageBytes + imageBytes / 2).toString).get)

  /** Writes an image the way a pull does, without a registry. */
  private def write(folder: Path): IO[Unit] = IO.blocking:
    Files.writeString(folder.resolve(ImageManifest.fileName), manifest(commit("a")).asJson.noSpaces)
    Files.write(
      Files.createDirectory(folder.resolve(ImageManifest.jarsFolder)).resolve("handler.jar"),
      new Array[Byte](imageBytes)
    )
    ()

  /** A pull that writes an image and notes which digest it was asked for. */
  private def pulling(asked: Ref[IO, List[Digest]]): ImageCache.Pull =
    (image, folder) => asked.update(_ :+ image) >> write(folder).as(Right(()))

  private def cacheOf(images: Int)(test: (ImageCache, Path, Ref[IO, List[Digest]]) => IO[Unit]): IO[Unit] =
    temporaryFolder.use: folder =>
      for
        asked <- IO.ref(List.empty[Digest])
        cache <- ImageCache.open(settings(folder, images), pulling(asked))
        _ <- test(cache, folder, asked)
      yield ()

  private def used(cache: ImageCache, pin: ImagePin): IO[Unit] =
    cache.use(pin).use(folder => IO(assert(folder.isRight, s"the image was not there to use: $folder")))

  private def warnings[A](test: IO[A]): IO[List[String]] =
    val logger = LoggerFactory.getLogger(classOf[ImageCache]).asInstanceOf[Logger]
    val heard = ListAppender[ILoggingEvent]()
    IO(heard.start()) >> IO(logger.addAppender(heard)) >>
      test.guarantee(IO(logger.detachAppender(heard)).void) >>
      IO(heard.list.asScala.toList.map(_.getFormattedMessage))

  test("an image is pulled when it is first used, and its folder is what the engine reads"):
    cacheOf(images = 2): (cache, folder, _) =>
      cache
        .use(a)
        .use: image =>
          IO:
            val found = image.toOption.get
            assertEquals(found.path, folder.resolve(folderOf(a)))
            assertEquals(found.manifest, manifest(commit("a")))
            assert(Files.exists(found.jars.resolve("handler.jar")))
            assertEquals(found.sources, found.path.resolve("sources"))

  test("an image the cache holds is not pulled again"):
    cacheOf(images = 2): (cache, _, asked) =>
      used(cache, a) >> used(cache, a) >> asked.get.assertEquals(List(digest('a')))

  test("many who ask for the same image at the same time share one pull"):
    val users = 8
    temporaryFolder.use: folder =>
      for
        asked <- IO.ref(List.empty[Digest])
        everyoneAsked <- CountDownLatch[IO](users)
        slowPull = (image: Digest, into: Path) =>
          asked.update(_ :+ image) >> everyoneAsked.await >> write(into).as(Right(()))
        cache <- ImageCache.open(settings(folder, images = 2), slowPull)
        _ <- List.fill(users)(everyoneAsked.release >> used(cache, a)).parSequence
        _ <- asked.get.assertEquals(List(digest('a')))
      yield ()

  test("over its size the cache removes the image used longest ago"):
    cacheOf(images = 2): (cache, folder, _) =>
      for
        _ <- used(cache, a)
        _ <- used(cache, b)
        _ <- used(cache, a)
        _ <- used(cache, c)
      yield assertEquals(namesIn(folder), Set(folderOf(a), folderOf(c)))

  test("an image in use is never removed: the pull goes on and the cache warns once that it is over its size"):
    cacheOf(images = 1): (cache, folder, _) =>
      val bothInUse = cache.use(a).use(_ => cache.use(b).use(_ => IO(namesIn(folder))))

      for
        heard <- warnings(bothInUse.assertEquals(Set(folderOf(a), folderOf(b))))
        _ = assertEquals(heard, List("image cache over IMAGE_CACHE_SIZE with every image in use"))
      yield assertEquals(namesIn(folder).size, 1)

  test("a pull that fails leaves no folder behind, and the next use pulls again"):
    temporaryFolder.use: folder =>
      for
        asked <- IO.ref(List.empty[Digest])
        failing = (image: Digest, into: Path) =>
          asked.update(_ :+ image) >> write(into).as(Left(RegistryFailed(RegistryFault.DigestMismatch)))
        cache <- ImageCache.open(settings(folder, images = 2), failing)
        first <- cache.use(a).use(IO.pure)
        second <- cache.use(a).use(IO.pure)
        _ <- asked.get.assertEquals(List(digest('a'), digest('a')))
      yield
        assertEquals(first, Left(RegistryFailed(RegistryFault.DigestMismatch)))
        assertEquals(second, Left(RegistryFailed(RegistryFault.DigestMismatch)))
        assertEquals(namesIn(folder), Set.empty[String])

  test("a pull that is cancelled leaves no folder behind, and the next use pulls again"):
    temporaryFolder.use: folder =>
      for
        asked <- IO.ref(List.empty[Digest])
        writing <- Deferred[IO, Unit]
        stuckOnce = (image: Digest, into: Path) =>
          asked
            .modify(before => (before :+ image, before.isEmpty))
            .flatMap: first =>
              write(into) >> (writing.complete(()) >> IO.never).whenA(first).as(Right(()))
        cache <- ImageCache.open(settings(folder, images = 2), stuckOnce)
        _ <- cache.use(a).use_.background.use(_ => writing.get)
        _ = assertEquals(namesIn(folder), Set.empty[String])
        _ <- used(cache, a)
      yield assertEquals(namesIn(folder), Set(folderOf(a)))

  test("one who waits for a pull that is cancelled is not left waiting, and gets the image"):
    temporaryFolder.use: folder =>
      for
        calls <- IO.ref(0)
        pulling <- Deferred[IO, Unit]
        stuckOnce = (_: Digest, into: Path) =>
          calls.getAndUpdate(_ + 1).flatMap(before => (pulling.complete(()) >> IO.never).whenA(before == 0)) >>
            write(into).as(Right(()))
        cache <- ImageCache.open(settings(folder, images = 2), stuckOnce)
        _ <- Supervisor[IO](await = false).use: supervisor =>
          for
            first <- supervisor.supervise(cache.use(a).use_)
            _ <- pulling.get
            second <- supervisor.supervise(used(cache, a))
            _ <- first.cancel
            _ <- second.joinWithNever
          yield ()
      yield assertEquals(namesIn(folder), Set(folderOf(a)))

  test("everyone who asks for an image whose pull fails gets the failure, whoever pulled"):
    temporaryFolder.use: folder =>
      for
        pulling <- Deferred[IO, Unit]
        mayFail <- Deferred[IO, Unit]
        failing = (_: Digest, _: Path) => pulling.complete(()) >> mayFail.get.as(Left(UnknownImage))
        cache <- ImageCache.open(settings(folder, images = 2), failing)
        found <- Supervisor[IO](await = false).use: supervisor =>
          for
            first <- supervisor.supervise(cache.use(a).use(IO.pure))
            _ <- pulling.get
            second <- supervisor.supervise(cache.use(a).use(IO.pure))
            _ <- mayFail.complete(())
            found <- List(first, second).traverse(_.joinWithNever)
          yield found
      yield assertEquals(found, List(Left(UnknownImage), Left(UnknownImage)))

  test("a digest that is not one names no image, and nothing is pulled"):
    cacheOf(images = 2): (cache, _, asked) =>
      cache.use(ImagePin(commit("a"), "sha256:../../elsewhere")).use(IO.pure).assertEquals(Left(UnknownImage)) >>
        asked.get.assertEquals(Nil)

  test("after a restart the cache holds what it held, and what a pull left unfinished is gone"):
    temporaryFolder.use: folder =>
      for
        asked <- IO.ref(List.empty[Digest])
        before <- ImageCache.open(settings(folder, images = 2), pulling(asked))
        _ <- used(before, a)
        _ <- IO.blocking(Files.createDirectories(folder.resolve("temporary-left-by-a-crash/jars")))
        restarted <- ImageCache.open(settings(folder, images = 2), pulling(asked))
        _ = assertEquals(namesIn(folder), Set(folderOf(a)))
        _ <- used(restarted, a)
        _ <- asked.get.assertEquals(List(digest('a')))
      yield ()

  test("after a restart the image used longest ago is still the first to go"):
    def lastUsed(folder: Path, pin: ImagePin, at: String): IO[Unit] =
      IO.blocking(Files.setLastModifiedTime(folder.resolve(folderOf(pin)), FileTime.from(Instant.parse(at)))).void

    temporaryFolder.use: folder =>
      for
        asked <- IO.ref(List.empty[Digest])
        before <- ImageCache.open(settings(folder, images = 2), pulling(asked))
        _ <- used(before, a) >> used(before, b)
        _ <- lastUsed(folder, a, "2026-12-02T00:00:00Z") >> lastUsed(folder, b, "2026-12-01T00:00:00Z")
        restarted <- ImageCache.open(settings(folder, images = 2), pulling(asked))
        _ <- used(restarted, c)
      yield assertEquals(namesIn(folder), Set(folderOf(a), folderOf(c)))

  test("using an image marks its folder, which is how a restart knows the order"):
    cacheOf(images = 2): (cache, folder, _) =>
      for
        _ <- used(cache, a)
        long = FileTime.from(Instant.parse("2026-01-01T00:00:00Z"))
        _ <- IO.blocking(Files.setLastModifiedTime(folder.resolve(folderOf(a)), long))
        _ <- used(cache, a)
        marked <- IO.blocking(Files.getLastModifiedTime(folder.resolve(folderOf(a))))
      yield assert(marked.compareTo(long) > 0)

  override def munitIOTimeout = 30.seconds
