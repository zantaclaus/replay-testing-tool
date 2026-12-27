package replay.imagebuild

import munit.FunSuite
import replay.domain.Digest
import replay.imagebuild.Fixtures.*

import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.zip.GZIPInputStream
import scala.util.Using

class LayerSpec extends FunSuite:

  private def file(text: String, changed: Instant = Instant.parse("2026-12-01T02:00:00Z")): Path =
    val written = Files.writeString(newFolder().resolve("file"), text)
    Files.setLastModifiedTime(written, FileTime.from(changed))

  private def layerOf(files: (String, Path)*): Layer = Layer.write(newFolder().resolve("layer.tar.gz"), files.toMap)

  test("a layer holds its files in name order, whatever order they were given in"):
    val layer = layerOf("jars/b.jar" -> file("b"), "manifest.json" -> file("{}"), "jars/a.jar" -> file("a"))

    assertEquals(entries(layer.blob.file).map(_.name), List("jars/a.jar", "jars/b.jar", "manifest.json"))

  test("a file keeps its bytes under the name it was given, however long the name"):
    val longName = "sources/" + List.fill(30)("package").mkString("/") + "/Handler.scala"

    val layer = layerOf(longName -> file("object Handler"))

    assertEquals(entries(layer.blob.file).map(entry => entry.name -> entry.text), List(longName -> "object Handler"))

  test("every entry is a plain file that anyone may read, owned by nobody and last changed at the epoch"):
    val layer = layerOf("manifest.json" -> file("{}"))

    assertEquals(
      entries(layer.blob.file),
      List(
        TarEntry(
          "manifest.json",
          "{}",
          plainFile = true,
          mode = Integer.parseInt("644", 8),
          owner = "0:0::",
          changed = Instant.EPOCH
        )
      )
    )

  test("the same names and bytes give the same digest, whenever the files were last changed"):
    val first = layerOf("a" -> file("one", changed = Instant.parse("2026-12-01T02:00:00Z")), "b" -> file("two"))
    val second = layerOf("b" -> file("two"), "a" -> file("one", changed = Instant.parse("2026-12-24T09:30:00Z")))

    assertEquals(second.blob.digest, first.blob.digest)
    assertEquals(second.diffId, first.diffId)

  test("one other byte gives another digest"):
    assertNotEquals(layerOf("a" -> file("one")).blob.digest, layerOf("a" -> file("ono")).blob.digest)

  test("one other name gives another digest"):
    assertNotEquals(layerOf("a" -> file("one")).blob.digest, layerOf("b" -> file("one")).blob.digest)

  test("the digest is that of the gzip file, the diff id that of the tar inside it, and the size that of the file"):
    val layer = layerOf("manifest.json" -> file("{}"))

    val gzip = Files.readAllBytes(layer.blob.file)
    val tar = Using.resource(new GZIPInputStream(Files.newInputStream(layer.blob.file)))(_.readAllBytes())
    assertEquals(layer.blob.digest, Digest.of(gzip))
    assertEquals(layer.diffId, Digest.of(tar))
    assertEquals(layer.blob.size, gzip.length.toLong)

  test("a layer of no files is still a tar a reader can open"):
    assertEquals(entries(layerOf().blob.file), Nil)
