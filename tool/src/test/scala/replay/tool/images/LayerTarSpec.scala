package replay.tool.images

import munit.FunSuite
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import replay.domain.Digest
import replay.tool.images.Fixtures.*
import replay.tool.settings.ByteSize

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, LinkOption, Path}

class LayerTarSpec extends FunSuite:

  /** A folder to unpack into, alone in a folder of its own, so anything written beside it shows. */
  private val target = FunFixture[Path](
    setup = _ => Files.createDirectory(Files.createTempDirectory("layer").resolve("image")),
    teardown = folder => delete(folder.getParent)
  )

  private def unpack(
      layer: Array[Byte],
      into: Path,
      limit: UnpackLimit = UnpackLimit(ByteSize.megabytes(1))
  ): Either[RegistryFault, Unit] =
    LayerTar.unpack(ByteArrayInputStream(layer), Digest.of(layer), into, limit)

  private def beside(folder: Path): Set[String] = namesIn(folder.getParent) - folder.getFileName.toString

  target.test("a layer is unpacked into its files, in their folders"): folder =>
    val layer = gzipTarOf("jars/handler.jar" -> "classes", "jars/lib/json.jar" -> "a library")

    assertEquals(unpack(layer, folder), Right(()))
    assertEquals(filesUnder(folder), Map("jars/handler.jar" -> "classes", "jars/lib/json.jar" -> "a library"))

  private val unsafeEntries: List[(String, (TarArchiveOutputStream, Path) => Unit)] = List(
    "an entry that climbs out with .." -> ((tar, _) => file(tar, "../escaped.txt", "out")),
    "an entry that climbs out from inside a folder" -> ((tar, _) => file(tar, "jars/../../escaped.txt", "out")),
    "an entry with an absolute path" ->
      ((tar, folder) => file(tar, folder.getParent.resolve("escaped.txt").toString, "out")),
    "a symbolic link" -> ((tar, _) => symbolicLink(tar, "jars/link", to = "../../escaped.txt")),
    "a hard link" -> ((tar, _) => hardLink(tar, "jars/link", to = "jars/handler.jar"))
  )

  unsafeEntries.foreach: (entry, write) =>
    target.test(s"$entry is refused, and nothing is written outside the folder"): folder =>
      val layer = gzipTar: tar =>
        file(tar, "jars/handler.jar", "classes")
        write(tar, folder)

      assertEquals(unpack(layer, folder), Left(RegistryFault.UnsafeEntry))
      assertEquals(beside(folder), Set.empty[String])
      assert(!Files.exists(folder.resolve("jars/link"), LinkOption.NOFOLLOW_LINKS))

  target.test("a layer whose bytes are not the ones its digest names is a digest mismatch"): folder =>
    val layer = gzipTarOf("jars/handler.jar" -> "classes")
    val another = Digest.of(gzipTarOf("jars/handler.jar" -> "other classes"))

    val unpacked =
      LayerTar.unpack(ByteArrayInputStream(layer), another, folder, UnpackLimit(ByteSize.megabytes(1)))

    assertEquals(unpacked, Left(RegistryFault.DigestMismatch))

  target.test("bytes that are not a gzip tar are an unreadable layer, named by the class of what was thrown"): folder =>
    val notALayer = "CANARY not a gzip tar".getBytes(UTF_8)

    assertEquals(unpack(notALayer, folder), Left(RegistryFault.LayerUnreadable("java.io.IOException")))

  target.test("a layer the disk does not take is told from one that does not read"): folder =>
    val inTheWay = Files.writeString(folder.resolve("jars"), "a file where the layer has a folder")

    val unpacked = unpack(gzipTarOf("jars/handler.jar" -> "classes"), folder)

    assertEquals(unpacked, Left(RegistryFault.NotStored("java.nio.file.FileAlreadyExistsException")))
    assert(Files.isRegularFile(inTheWay))

  target.test("a small layer that unpacks to more than an image may take is stopped before it is all written"):
    folder =>
      val layer = gzipTarOf("jars/handler.jar" -> "0" * (3 * 1024 * 1024))
      assert(layer.length < 10_000, layer.length)

      assertEquals(unpack(layer, folder), Left(RegistryFault.TooLarge))
      assert(Files.size(folder.resolve("jars/handler.jar")) <= 1024 * 1024)

  target.test("the layers of an image share one limit"): folder =>
    val limit = UnpackLimit(ByteSize.bytes(10))

    assertEquals(unpack(gzipTarOf("sources/A.scala" -> "12345678"), folder, limit), Right(()))
    assertEquals(unpack(gzipTarOf("jars/handler.jar" -> "12345678"), folder, limit), Left(RegistryFault.TooLarge))

  target.test("a layer of more files than an image may have is stopped, however small they are"): folder =>
    val layer = gzipTarOf("sources/A" -> "", "sources/B" -> "", "sources/C" -> "")

    val unpacked = unpack(layer, folder, UnpackLimit(ByteSize.megabytes(1), files = 2))

    assertEquals(unpacked, Left(RegistryFault.TooLarge))
    assertEquals(filesUnder(folder).keySet, Set("sources/A", "sources/B"))

  test("a file is read from a layer held in memory, however the tar writes its path"):
    val layer = gzipTarOf("other.txt" -> "other", "./manifest.json" -> """{"commit":"c"}""")

    val read = LayerTar.file(layer, "manifest.json", limit = 1024).map(String(_, UTF_8))

    assertEquals(read, Some("""{"commit":"c"}"""))

  test("a layer that lacks the file asked for, or is no gzip tar, does not hold it"):
    val layers = List(gzipTarOf("other.txt" -> "other"), "not a gzip tar".getBytes(UTF_8))

    assertEquals(layers.flatMap(LayerTar.file(_, "manifest.json", limit = 1024)), Nil)
