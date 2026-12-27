package replay.tool.coverage

import cats.effect.{IO, Resource}
import doobie.implicits.*
import fs2.io.file.Files as TemporaryFiles
import replay.domain.Fixtures.commit
import replay.domain.ImageManifest
import replay.tool.database.PostgresSuite
import replay.tool.images.{ImageFolder, ImagePin}
import replay.tool.report.SourceSkip

import java.nio.file.Files
import java.time.Instant

class SourcesSpec extends PostgresSuite:

  private val allocator = "com/example/allocation/Allocator.scala"
  private val allocatorText = "package com.example.allocation\n\nfinal class Allocator\n"
  private val manifest = ImageManifest(
    commit = commit("3f2a9c1d"),
    builtAt = Instant.parse("2026-12-08T03:00:00Z"),
    adapterApi = 1,
    handlers = Nil,
    classPath = Nil,
    testJars = Nil,
    sourceRoots = List("main/scala", "generated/scala")
  )

  /** An image folder with these files, each by its path under the folder. */
  private def imageWith(files: (String, String)*): Resource[IO, ImageFolder] =
    TemporaryFiles[IO].tempDirectory
      .map(_.toNioPath)
      .evalTap: folder =>
        IO.blocking:
          files.foreach: (path, text) =>
            val file = folder.resolve(path)
            Files.createDirectories(file.getParent)
            Files.writeString(file, text)
      .map(ImageFolder(_, manifest))

  private def sources = Sources(transactor)

  private def replayOf(pin: ImagePin) =
    CoverageFixtures.replay(pin, "allocate-order", coverage = true).transact(transactor)

  private def storedFiles(pin: ImagePin): IO[Int] =
    sql"SELECT count(*) FROM image_source WHERE image_digest = ${pin.digest}".query[Int].unique.transact(transactor)

  test("the text of a measured file is kept, and read back for a replay of its image"):
    imageWith(s"sources/main/scala/$allocator" -> allocatorText).use: image =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        skipped <- sources.keep(pin.digest, image, List(allocator))
        read <- sources.read(replay, allocator)
      yield
        assertEquals(skipped, Map.empty)
        assertEquals(read, Some(SourceText(allocator, allocatorText)))

  test("keeping the files of an image again changes nothing"):
    imageWith(s"sources/main/scala/$allocator" -> allocatorText).use: image =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        _ <- sources.keep(pin.digest, image, List(allocator))
        again <- sources.keep(pin.digest, image, List(allocator))
        stored <- storedFiles(pin)
        read <- sources.read(replay, allocator)
      yield
        assertEquals(again, Map.empty)
        assertEquals(stored, 1)
        assertEquals(read, Some(SourceText(allocator, allocatorText)))

  test("a file that is the same under two source roots is kept"):
    val folder = imageWith(
      s"sources/generated/scala/$allocator" -> allocatorText,
      s"sources/main/scala/$allocator" -> allocatorText
    )

    folder.use: image =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        _ <- sources.keep(pin.digest, image, List(allocator))
        read <- sources.read(replay, allocator)
      yield assertEquals(read.map(_.text), Some(allocatorText))

  test("two files of one package and name are skipped, because the coverage of both is counted as one file's"):
    val folder = imageWith(
      s"sources/main/scala/$allocator" -> allocatorText,
      s"sources/generated/scala/$allocator" -> "// another file\n"
    )

    folder.use: image =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, image, List(allocator))
        stored <- storedFiles(pin)
      yield
        assertEquals(skipped, Map(allocator -> SourceSkip.SeveralFiles))
        assertEquals(stored, 0)

  test("a file under no source root is skipped as 'not under sources'"):
    imageWith(s"sources/other/scala/$allocator" -> allocatorText).use: image =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, image, List(allocator))
      yield assertEquals(skipped, Map(allocator -> SourceSkip.NotUnderSources))

  test("a path that leaves the image's sources is skipped as 'not under sources', whatever it points to"):
    val outside = s"../../${ImageManifest.fileName}"

    imageWith(ImageManifest.fileName -> "{}", s"sources/main/scala/$allocator" -> allocatorText).use: image =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, image, List(outside))
        stored <- storedFiles(pin)
      yield
        assertEquals(skipped, Map(outside -> SourceSkip.NotUnderSources))
        assertEquals(stored, 0)

  test("a file that may not be kept is skipped by its reason, and the files beside it are kept"):
    val keys = "com/example/allocation/Keys.scala"
    val folder = imageWith(
      s"sources/main/scala/$allocator" -> allocatorText,
      s"sources/main/scala/$keys" -> "val apiKey = \"k-1234567890\"\n"
    )

    folder.use: image =>
      for
        pin <- CoverageFixtures.newPin
        replay <- replayOf(pin)
        skipped <- sources.keep(pin.digest, image, List(allocator, keys))
        stored <- storedFiles(pin)
        readSkipped <- sources.read(replay, keys)
      yield
        assertEquals(skipped, Map(keys -> SourceSkip.LooksLikeCredential))
        assertEquals(stored, 1)
        assertEquals(readSkipped, None)

  test("a file larger than 512 KB is skipped without its text being held"):
    val large = ("// " + "x" * 60 + "\n") * (SourceCheck.maxBytes / 32)

    imageWith(s"sources/main/scala/$allocator" -> large).use: image =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, image, List(allocator))
      yield assertEquals(skipped, Map(allocator -> SourceSkip.TooLarge))

  test("of more files than are read together, every one is kept or skipped"):
    val paths = (1 to 120).toList.map(number => s"com/example/File$number.scala")
    val (there, missing) = paths.partition(_ != "com/example/File77.scala")

    imageWith(there.map(path => s"sources/main/scala/$path" -> allocatorText)*).use: image =>
      for
        pin <- CoverageFixtures.newPin
        skipped <- sources.keep(pin.digest, image, paths)
        stored <- storedFiles(pin)
      yield
        assertEquals(skipped, missing.map(_ -> SourceSkip.NotUnderSources).toMap)
        assertEquals(stored, 119)

  test("a path with a character no text in Postgres can hold is a file that was not kept"):
    for
      pin <- CoverageFixtures.newPin
      replay <- replayOf(pin)
      read <- sources.read(replay, "com/example/\u0000.scala")
    yield assertEquals(read, None)

  test("a replay of another image does not read the file"):
    imageWith(s"sources/main/scala/$allocator" -> allocatorText).use: image =>
      for
        pin <- CoverageFixtures.newPin
        otherPin <- CoverageFixtures.newPin
        otherReplay <- replayOf(otherPin)
        _ <- sources.keep(pin.digest, image, List(allocator))
        read <- sources.read(otherReplay, allocator)
      yield assertEquals(read, None)
