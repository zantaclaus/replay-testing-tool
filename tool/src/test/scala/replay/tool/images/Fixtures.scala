package replay.tool.images

import cats.effect.{IO, Resource}
import org.apache.commons.compress.archivers.tar.{TarArchiveEntry, TarArchiveOutputStream, TarConstants}
import replay.domain.{ImageHandler, ImageManifest}

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.zip.GZIPOutputStream
import scala.jdk.StreamConverters.*
import scala.util.Using

object Fixtures:

  /** A full commit made of one hex character and a tail, so two commits can share a start. */
  def commit(start: String): String = start + "0" * (40 - start.length)

  def digest(character: Char): Digest = Digest.parse("sha256:" + character.toString * 64).get

  def manifest(commit: String, builtAt: String = "2026-12-01T00:00:00Z"): ImageManifest =
    ImageManifest(
      commit = commit,
      builtAt = Instant.parse(builtAt),
      adapterApi = 1,
      handlers = List(
        ImageHandler("allocate-order", "com.example.AllocateOrderAdapter"),
        ImageHandler("release-order", "com.example.ReleaseOrderAdapter")
      ),
      classPath = List("handler.jar"),
      testJars = List("handler-tests.jar"),
      sourceRoots = List("src/main/scala")
    )

  def image(commit: String, builtAt: String = "2026-12-01T00:00:00Z"): FixtureImage =
    FixtureImage(
      manifest(commit, builtAt),
      sources = Map("src/main/scala/com/example/Allocate.scala" -> s"// the source of $commit"),
      jars = Map("handler.jar" -> s"the classes of $commit", "handler-tests.jar" -> s"the tests of $commit")
    )

  /** A gzip tar of what `write` puts into it. */
  def gzipTar(write: TarArchiveOutputStream => Unit): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    Using.resource(TarArchiveOutputStream(GZIPOutputStream(bytes)))(write)
    bytes.toByteArray

  def gzipTarOf(files: (String, String)*): Array[Byte] =
    gzipTar(tar => files.foreach((name, text) => file(tar, name, text)))

  def file(tar: TarArchiveOutputStream, name: String, text: String): Unit =
    val entry = TarArchiveEntry(name, true)
    entry.setSize(text.getBytes(UTF_8).length.toLong)
    tar.putArchiveEntry(entry)
    tar.write(text.getBytes(UTF_8))
    tar.closeArchiveEntry()

  def symbolicLink(tar: TarArchiveOutputStream, name: String, to: String): Unit =
    link(tar, name, to, TarConstants.LF_SYMLINK)

  def hardLink(tar: TarArchiveOutputStream, name: String, to: String): Unit =
    link(tar, name, to, TarConstants.LF_LINK)

  private def link(tar: TarArchiveOutputStream, name: String, to: String, kind: Byte): Unit =
    val entry = TarArchiveEntry(name, kind)
    entry.setLinkName(to)
    tar.putArchiveEntry(entry)
    tar.closeArchiveEntry()

  /** A folder of its own for one test, removed with everything in it. */
  val temporaryFolder: Resource[IO, Path] =
    Resource.make(IO.blocking(Files.createTempDirectory("images")))(folder => IO.blocking(delete(folder)))

  /** Every file under `folder` with its text, by its path from the folder. */
  def filesUnder(folder: Path): Map[String, String] =
    Using.resource(Files.walk(folder)): found =>
      found
        .toScala(List)
        .filter(Files.isRegularFile(_))
        .map(file => folder.relativize(file).toString -> Files.readString(file))
        .toMap

  def namesIn(folder: Path): Set[String] =
    Using.resource(Files.list(folder))(_.toScala(Set).map(_.getFileName.toString))

  def delete(folder: Path): Unit =
    Using.resource(Files.walk(folder))(_.toScala(List).reverse.foreach(Files.delete))
