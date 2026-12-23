package replay.tool.images

import munit.FunSuite
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import replay.tool.images.Fixtures.*

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, LinkOption, Path}

class LayerTarSpec extends FunSuite:

  /** A folder to unpack into, alone in a folder of its own, so anything written beside it shows. */
  private val target = FunFixture[Path](
    setup = _ => Files.createDirectory(Files.createTempDirectory("layer").resolve("image")),
    teardown = folder => delete(folder.getParent)
  )

  private def unpack(layer: Array[Byte], into: Path): Either[RegistryFault, Unit] =
    LayerTar.unpack(ByteArrayInputStream(layer), Digest.of(layer), into)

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

    assertEquals(LayerTar.unpack(ByteArrayInputStream(layer), another, folder), Left(RegistryFault.DigestMismatch))

  target.test("bytes that are not a gzip tar are an unreadable layer, named by the class of what was thrown"): folder =>
    val notALayer = "CANARY not a gzip tar".getBytes(UTF_8)

    assertEquals(unpack(notALayer, folder), Left(RegistryFault.LayerUnreadable("java.io.IOException")))

  test("a file is read from a layer held in memory, however the tar writes its path"):
    val layer = gzipTarOf("other.txt" -> "other", "./manifest.json" -> """{"commit":"c"}""")

    val read = LayerTar.file(layer, "manifest.json", limit = 1024).map(String(_, UTF_8))

    assertEquals(read, Right("""{"commit":"c"}"""))

  test("a layer that lacks the file asked for is malformed"):
    val layer = gzipTarOf("other.txt" -> "other")

    assertEquals(LayerTar.file(layer, "manifest.json", limit = 1024).map(_.length), Left(RegistryFault.Malformed))
