package replay.tool.coverage

import cats.effect.{IO, Resource}
import doobie.implicits.*
import fs2.io.file.Files as TemporaryFiles
import replay.domain.ImageManifest
import replay.tool.database.PostgresSuite
import replay.tool.images.ImagePin
import replay.tool.report.SourceSkip

import java.nio.file.{Files, Path}

class SourcesSpec extends PostgresSuite:

  private val allocator = "com/example/allocation/Allocator.scala"
  private val allocatorText = "package com.example.allocation\n\nfinal class Allocator\n"
  private val roots = List("main/scala", "generated/scala")

  /** An image folder with these files, each by its path under the folder. */
  private def imageWith(files: (String, String)*): Resource[IO, Path] =
    TemporaryFiles[IO].tempDirectory
      .map(_.toNioPath)
      .evalTap: folder =>
        IO.blocking:
          files.foreach: (path, text) =>
            val file = folder.resolve(path)
            Files.createDirectories(file.getParent)
            Files.writeString(file, text)

  private def sources = Sources(transactor)

  private def replayOf(pin: ImagePin) =
    CoverageFixtures.replay(pin, "allocate-order", coverage = true).transact(transactor)

  private def storedFiles(pin: ImagePin): IO[Int] =
    sql"SELECT count(*) FROM image_source WHERE image_digest = ${pin.digest}".query[Int].unique.transact(transactor)

  test("the text of a measured file is kept, and read back for a replay of its image"):
    imageWith(s"sources/main/scala/$allocator" -> allocatorText).use: folder =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        skipped <- sources.keep(pin.digest, folder, roots, List(allocator))
        read <- sources.read(replay, allocator)
      yield
        assertEquals(skipped, Map.empty)
        assertEquals(read, Some(SourceText(allocator, allocatorText)))

  test("keeping the files of an image again changes nothing"):
    imageWith(s"sources/main/scala/$allocator" -> allocatorText).use: folder =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        _ <- sources.keep(pin.digest, folder, roots, List(allocator))
        again <- sources.keep(pin.digest, folder, roots, List(allocator))
        stored <- storedFiles(pin)
        read <- sources.read(replay, allocator)
      yield
        assertEquals(again, Map.empty)
        assertEquals(stored, 1)
        assertEquals(read, Some(SourceText(allocator, allocatorText)))

  test("a file under two source roots is taken from the first, in the manifest's order"):
    val image = imageWith(
      s"sources/generated/scala/$allocator" -> "// generated\n",
      s"sources/main/scala/$allocator" -> allocatorText
    )

    image.use: folder =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        _ <- sources.keep(pin.digest, folder, roots, List(allocator))
        read <- sources.read(replay, allocator)
      yield assertEquals(read.map(_.text), Some(allocatorText))

  test("a file under no source root is skipped as 'not under sources'"):
    imageWith(s"sources/other/scala/$allocator" -> allocatorText).use: folder =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, folder, roots, List(allocator))
      yield assertEquals(skipped, Map(allocator -> SourceSkip.NotUnderSources))

  test("a path that leaves the image's sources is skipped as 'not under sources', whatever it points to"):
    val outside = s"../../${ImageManifest.fileName}"

    imageWith(ImageManifest.fileName -> "{}", s"sources/main/scala/$allocator" -> allocatorText).use: folder =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, folder, roots, List(outside))
        stored <- storedFiles(pin)
      yield
        assertEquals(skipped, Map(outside -> SourceSkip.NotUnderSources))
        assertEquals(stored, 0)

  test("a file that may not be kept is skipped by its reason, and the files beside it are kept"):
    val keys = "com/example/allocation/Keys.scala"
    val image = imageWith(
      s"sources/main/scala/$allocator" -> allocatorText,
      s"sources/main/scala/$keys" -> "val apiKey = \"k-1234567890\"\n"
    )

    image.use: folder =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        skipped <- sources.keep(pin.digest, folder, roots, List(allocator, keys))
        stored <- storedFiles(pin)
        readSkipped <- sources.read(replay, keys)
      yield
        assertEquals(skipped, Map(keys -> SourceSkip.LooksLikeCredential))
        assertEquals(stored, 1)
        assertEquals(readSkipped, None)

  test("a file larger than 512 KB is skipped without its text being held"):
    val large = ("// " + "x" * 60 + "\n") * (SourceCheck.maxBytes / 32)

    imageWith(s"sources/main/scala/$allocator" -> large).use: folder =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, folder, roots, List(allocator))
      yield assertEquals(skipped, Map(allocator -> SourceSkip.TooLarge))

  test("a replay of another image does not read the file"):
    imageWith(s"sources/main/scala/$allocator" -> allocatorText).use: folder =>
      for
        pin <- CoverageFixtures.newPin
        otherPin <- CoverageFixtures.newPin
        otherReplay <- replayOf(otherPin)
        _ <- sources.keep(pin.digest, folder, roots, List(allocator))
        read <- sources.read(otherReplay, allocator)
      yield assertEquals(read, None)
