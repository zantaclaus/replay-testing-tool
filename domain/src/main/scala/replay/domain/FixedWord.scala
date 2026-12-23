package replay.domain

import io.circe.{Codec, Decoder, Encoder}

/** A closed set of values written as fixed words in JSON and SQL. A word outside the set does not decode, and the
  * failure does not repeat it.
  */
object FixedWord:

  def codec[A](values: Array[A])(word: A => String): Codec[A] =
    val byWord = values.map(value => word(value) -> value).toMap
    Codec.from(
      Decoder.decodeString.emap(text => byWord.get(text).toRight("not one of the fixed words")),
      Encoder.encodeString.contramap(word)
    )
