package replay.tool.images

import doobie.Meta
import io.circe.{Codec, Decoder, Encoder}

import java.security.MessageDigest
import java.util.HexFormat

/** A SHA-256 content digest as a registry writes it: `sha256:` and 64 lowercase hex characters. Nothing else is a
  * digest, so one can name a folder or a registry path as it is.
  */
opaque type Digest = String

object Digest:

  private val shape = "sha256:[0-9a-f]{64}".r

  def parse(text: String): Option[Digest] = Option.when(shape.matches(text))(text)

  def of(bytes: Array[Byte]): Digest = finished(sha256.digest(bytes))

  private[images] def sha256: MessageDigest = MessageDigest.getInstance("SHA-256")

  /** The digest of everything a `sha256` was fed. */
  private[images] def finished(hash: Array[Byte]): Digest = "sha256:" + HexFormat.of().formatHex(hash)

  given Codec[Digest] =
    Codec.from(Decoder.decodeString.emap(parse(_).toRight("not a digest")), Encoder.encodeString.contramap(_.written))

  given Meta[Digest] = Meta.StringMeta.tiemap(parse(_).toRight("not a digest"))(_.written)

  extension (digest: Digest)
    def written: String = digest
    def hex: String = digest.stripPrefix("sha256:")
