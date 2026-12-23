package replay.imagebuild

import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.util.HexFormat

/** A file the registry stores under the digest of its bytes. */
private[imagebuild] final case class Blob(file: Path, digest: String, size: Long)

private[imagebuild] object Blob:

  def write(file: Path, bytes: Array[Byte]): Blob =
    Files.write(file, bytes)
    Blob(file, digestOf(bytes), bytes.length.toLong)

  def digestOf(bytes: Array[Byte]): String = named(sha256().digest(bytes))

  def sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")

  /** A digest the way a registry writes it. */
  def named(sha256: Array[Byte]): String = s"sha256:${HexFormat.of().formatHex(sha256)}"
