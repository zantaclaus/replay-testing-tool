package replay.protocol

import io.circe.{Codec, Decoder, Encoder}

import java.util.Base64
import scala.util.Try

/** A piece of the JaCoCo execution data of one hour. The pieces of an hour, joined in the order sent, are the data. */
opaque type CoverageChunk = String

object CoverageChunk:

  def apply(bytes: Array[Byte]): CoverageChunk = Base64.getEncoder.encodeToString(bytes)

  extension (chunk: CoverageChunk) def bytes: Array[Byte] = Base64.getDecoder.decode(chunk)

  given Codec[CoverageChunk] = Codec.from(
    Decoder.decodeString.emap(text =>
      Try(Base64.getDecoder.decode(text)).toOption.map(_ => text).toRight("not base64")
    ),
    Encoder.encodeString
  )
