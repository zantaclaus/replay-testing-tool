package replay.protocol

import io.circe.Encoder
import io.circe.syntax.*

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8

object Framing:

  val LengthBytes = 4

  /** The bytes to write for one frame: its length, then its JSON. */
  def encode[A: Encoder](frame: A): Either[FrameError, Array[Byte]] =
    val json = frame.asJson.noSpaces.getBytes(UTF_8)
    Either.cond(
      json.length <= Protocol.MaxFrameBytes,
      ByteBuffer.allocate(LengthBytes + json.length).putInt(json.length).put(json).array,
      FrameError.Oversize
    )
