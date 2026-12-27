package replay.tool.images

import org.apache.commons.compress.archivers.tar.{TarArchiveEntry, TarArchiveInputStream}
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import replay.domain.Digest

import java.io.{BufferedInputStream, ByteArrayInputStream, IOException, InputStream, OutputStream}
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.{Files, Path}
import java.security.DigestInputStream
import scala.util.Using
import scala.util.control.NonFatal

/** Reading a layer, which is a gzip tar. Blocking. */
private[images] object LayerTar:

  /** Writes the files of a layer under `folder` and checks the layer against its digest while reading it. A link, an
    * entry that would land outside `folder`, or more than the limit allows stops the unpacking. After a failure
    * `folder` may hold a part of the layer; whoever made the folder throws it away.
    */
  def unpack(layer: InputStream, digest: Digest, folder: Path, limit: UnpackLimit): Either[RegistryFault, Unit] =
    val hashed = DigestInputStream(layer, Digest.sha256())
    val root = folder.toAbsolutePath.normalize
    try
      // The gzip reader steps back over bytes it read too far when its input lets it, and a step back under the hash
      // would count them wrongly. It steps back in this buffer instead.
      Using.resource(TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(hashed)))): tar =>
        if !entries(tar).forall(write(tar, _, root, limit)) then Left(RegistryFault.UnsafeEntry)
        else
          // A tar reader stops at the end of the archive, and the digest is of every byte of the layer.
          hashed.transferTo(OutputStream.nullOutputStream())
          val read = Digest.finished(hashed.getMessageDigest.digest())
          Either.cond(read == digest, (), RegistryFault.DigestMismatch)
    catch
      case OverLimit => Left(RegistryFault.TooLarge)
      case NotWritten(cause) => Left(RegistryFault.NotStored(cause.getClass.getName))
      case NonFatal(thrown) => Left(RegistryFault.LayerUnreadable(thrown.getClass.getName))

  /** The file `name` of a layer held in memory, cut off at `limit` bytes. None when the layer has no such file, or is
    * not a gzip tar.
    */
  def file(layer: Array[Byte], name: String, limit: Int): Option[Array[Byte]] =
    try
      Using.resource(TarArchiveInputStream(GzipCompressorInputStream(ByteArrayInputStream(layer)))): tar =>
        entries(tar)
          .find(entry => entry.isFile && Path.of(entry.getName).normalize == Path.of(name))
          .map(_ => tar.readNBytes(limit))
    catch case NonFatal(_) => None

  private def entries(tar: TarArchiveInputStream): Iterator[TarArchiveEntry] =
    Iterator.continually(Option(tar.getNextEntry)).takeWhile(_.isDefined).flatten

  /** False for an entry that must not be written, which is then not written. */
  private def write(tar: TarArchiveInputStream, entry: TarArchiveEntry, root: Path, limit: UnpackLimit): Boolean =
    val path = root.resolve(entry.getName).normalize
    val safe = !entry.isLink && !entry.isSymbolicLink && path.startsWith(root)
    if !limit.allowsFile() then throw OverLimit
    if safe then
      val _ = onDisk(Files.createDirectories(if entry.isDirectory then path else path.getParent))
      if !entry.isDirectory then
        Using.resource(onDisk(Files.newOutputStream(path, CREATE_NEW))): file =>
          Iterator
            .continually(tar.readNBytes(copiedAtOnce))
            .takeWhile(_.nonEmpty)
            .foreach: bytes =>
              if !limit.allows(bytes.length) then throw OverLimit
              onDisk(file.write(bytes))
    safe

  private val copiedAtOnce = 64 * 1024

  private object OverLimit extends RuntimeException

  private final case class NotWritten(cause: IOException) extends RuntimeException(cause)

  /** Tells a disk that takes no more from a layer that does not read: a copy from one to the other fails with the same
    * exception on either side.
    */
  private def onDisk[A](write: => A): A =
    try write
    catch case thrown: IOException => throw NotWritten(thrown)
