package replay.tool.images

import cats.effect.IO
import replay.domain.Digest
import replay.tool.images.Fixtures.*
import replay.tool.images.ImageFailure.UnknownImage
import replay.tool.images.ImageReference.Tag
import replay.tool.settings.{ByteSize, ImageCacheSettings}

import java.nio.file.Path

class ImagePullSpec extends RegistrySuite:

  private val first = image(commit("a"))
  private val second = image(commit("b"))

  private def cacheOf(repository: Repository)(test: (ImageCache, Path) => IO[Unit]): IO[Unit] =
    temporaryFolder.use: folder =>
      ImageCache
        .open(
          ImageCacheSettings(folder, ByteSize.megabytes(64)),
          ImagePull(repository.read(), ByteSize.megabytes(64)).into
        )
        .flatMap(test(_, folder))

  private def filesOf(cache: ImageCache, pin: ImagePin): IO[Either[ImageFailure, Map[String, String]]] =
    cache.use(pin).use(found => IO.blocking(found.map(image => filesUnder(image.path))))

  test("a pulled image holds the manifest, the sources and the jars that were pushed, where the engine reads them"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      _ <- cacheOf(repository): (cache, _) =>
        cache
          .use(first.pin)
          .use: found =>
            IO.blocking:
              val image = found.toOption.get
              assertEquals(filesUnder(image.path), first.files)
              assertEquals(image.manifest, first.manifest)
              assertEquals(filesUnder(image.jars).keySet, Set("handler.jar", "handler-tests.jar"))
              assertEquals(filesUnder(image.sources).keySet, Set("src/main/scala/com/example/Allocate.scala"))
    yield ()

  test("a pull downloads each layer once, and a second use of the image downloads nothing"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      _ <- cacheOf(repository)((cache, _) => filesOf(cache, first.pin) >> filesOf(cache, first.pin).void)
      downloads <- repository.downloads
    yield assertEquals(downloads.sorted, first.layers.map(Digest.of(_).text).sorted)

  test("moving a tag after it was resolved does not change what its pin pulls"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      images <- Images(repository.read())
      resolved <- images.image(Tag(pullRequest(7))).map(_.toOption.get.pin)
      _ <- repository.push(second, "PR-7")
      moved <- images.image(Tag(pullRequest(7))).map(_.toOption.get.pin)
      _ <- cacheOf(repository): (cache, _) =>
        filesOf(cache, resolved).assertEquals(Right(first.files)) >>
          filesOf(cache, moved).assertEquals(Right(second.files))
    yield
      assertEquals(resolved, first.pin)
      assertEquals(moved, second.pin)

  test("a pin of an image the registry lacks is an unknown image and leaves nothing in the cache"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      _ <- cacheOf(repository): (cache, folder) =>
        filesOf(cache, second.pin).assertEquals(Left(UnknownImage)) >>
          IO.blocking(assertEquals(namesIn(folder), Set.empty[String]))
    yield ()
