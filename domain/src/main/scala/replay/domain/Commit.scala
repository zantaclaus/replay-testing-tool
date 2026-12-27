package replay.domain

import io.circe.{Codec, Decoder, Encoder}

/** The full commit an image was built from: 40 hex characters in lower case. */
final case class Commit private (text: String)

object Commit:

  private val shape = "[0-9a-f]{40}".r

  def parse(text: String): Option[Commit] = Option.when(shape.matches(text))(Commit(text))

  given Codec[Commit] =
    Codec.from(Decoder.decodeString.emap(parse(_).toRight("not a commit")), Encoder.encodeString.contramap(_.text))
