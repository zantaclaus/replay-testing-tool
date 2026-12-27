package replay.imagebuild

import replay.domain.Digest

import java.nio.file.{Files, Path}

/** A file the registry stores under the digest of its bytes. */
private[imagebuild] final case class Blob(file: Path, digest: Digest, size: Long)

private[imagebuild] object Blob:

  def write(file: Path, bytes: Array[Byte]): Blob =
    Files.write(file, bytes)
    Blob(file, Digest.of(bytes), bytes.length.toLong)
