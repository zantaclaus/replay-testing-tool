package replay.imagebuild

import org.apache.commons.compress.archivers.tar.{TarArchiveEntry, TarArchiveOutputStream}
import replay.domain.Digest

import java.io.BufferedOutputStream
import java.nio.file.{Files, Path}
import java.security.DigestOutputStream
import java.util.zip.GZIPOutputStream
import scala.util.Using

/** One layer of an image: a gzip tar, and the digest of the tar inside it, which the image's config lists. */
private[imagebuild] final case class Layer(blob: Blob, diffId: Digest)

private[imagebuild] object Layer:

  private val readableByAll = Integer.parseInt("644", 8)

  /** Writes the layer of `files`, each under the name it is given.
    *
    * The same names and bytes give the same tar, whenever, wherever and by whom the layer is written: entries are in
    * name order, plain files of user 0 with no user name, last changed at the epoch. Folders get no entry of their own.
    * The gzip header holds no time and no file name, so the layer's digest is the same too, as long as the JDK's
    * deflate is: the diff id never depends on the JDK, the digest of the compressed file can.
    */
  def write(target: Path, files: Map[String, Path]): Layer =
    val gzipDigest = Digest.sha256()
    val tarDigest = Digest.sha256()
    val gzip = new GZIPOutputStream(
      new DigestOutputStream(new BufferedOutputStream(Files.newOutputStream(target)), gzipDigest)
    )
    Using.resource(new TarArchiveOutputStream(new DigestOutputStream(gzip, tarDigest))): tar =>
      tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
      files.toList
        .sortBy((name, _) => name)
        .foreach: (name, file) =>
          val entry = new TarArchiveEntry(name)
          entry.setSize(Files.size(file))
          entry.setMode(readableByAll)
          entry.setModTime(0L)
          entry.setIds(0, 0)
          entry.setNames("", "")
          tar.putArchiveEntry(entry)
          Files.copy(file, tar)
          tar.closeArchiveEntry()
    Layer(Blob(target, Digest.finished(gzipDigest.digest()), Files.size(target)), Digest.finished(tarDigest.digest()))
