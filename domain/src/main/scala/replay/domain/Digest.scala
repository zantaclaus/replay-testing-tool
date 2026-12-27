package replay.domain

import io.circe.{Codec, Decoder, Encoder}

import java.security.MessageDigest
import java.util.HexFormat

/** A SHA-256 content digest as a registry writes it: `sha256:` and 64 lowercase hex characters. Nothing else is a
  * digest, so one can name a folder or a registry path as it is.
  */
final case class Digest private (text: String):
  def hex: String = text.stripPrefix("sha256:")

object Digest:

  private val shape = "sha256:[0-9a-f]{64}".r

  def parse(text: String): Option[Digest] = Option.when(shape.matches(text))(Digest(text))

  def of(bytes: Array[Byte]): Digest = finished(sha256().digest(bytes))

  /** What works a digest out piece by piece. */
  def sha256(): MessageDigest = MessageDigest.getInstance("SHA-256")

  /** The digest a `sha256` came to. */
  def finished(hash: Array[Byte]): Digest = Digest(s"sha256:${HexFormat.of().formatHex(hash)}")

  given Codec[Digest] =
    Codec.from(Decoder.decodeString.emap(parse(_).toRight("not a digest")), Encoder.encodeString.contramap(_.text))
