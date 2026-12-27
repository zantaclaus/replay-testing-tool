package replay.protocol

import io.circe.Decoder
import io.circe.jawn.decodeByteArray
import replay.protocol.FrameDecoder.{State, Step}

import java.nio.ByteBuffer

/** Turns the bytes read from the socket into frames, however the bytes were cut into reads. It is a value: feeding
  * bytes gives the frames they complete and the decoder for the bytes that follow.
  */
final class FrameDecoder[A: Decoder] private (state: State):

  def feed(bytes: Array[Byte]): Step[A] = read(state, bytes, from = 0, frames = Vector.empty)

  @annotation.tailrec
  private def read(state: State, bytes: Array[Byte], from: Int, frames: Vector[A]): Step[A] =
    val available = bytes.length - from
    state match
      case _ if available == 0 => Step(frames, Right(new FrameDecoder(state)))

      case State.Length(known) if known.length + available < Framing.LengthBytes =>
        Step(frames, Right(new FrameDecoder(State.Length(known ++ bytes.drop(from)))))

      case State.Length(known) =>
        val taken = Framing.LengthBytes - known.length
        val length = Integer.toUnsignedLong(ByteBuffer.wrap(known ++ bytes.slice(from, from + taken)).getInt)
        if length > Protocol.MaxFrameBytes then Step(frames, Left(FrameError.Oversize))
        else if length == 0 then Step(frames, Left(FrameError.Malformed))
        else read(State.Body(length.toInt, Vector.empty, 0), bytes, from + taken, frames)

      case State.Body(length, parts, received) if received + available < length =>
        Step(frames, Right(new FrameDecoder(State.Body(length, parts :+ bytes.drop(from), received + available))))

      case State.Body(length, parts, received) =>
        val taken = length - received
        decodeByteArray[A]((parts :+ bytes.slice(from, from + taken)).toArray.flatten) match
          case Right(frame) => read(State.start, bytes, from + taken, frames :+ frame)
          case Left(_) => Step(frames, Left(FrameError.Malformed))

object FrameDecoder:

  def apply[A: Decoder]: FrameDecoder[A] = new FrameDecoder(State.start)

  /** The frames completed by the bytes fed, and what reads the next bytes. After an error the stream cannot be read any
    * further: where the next frame starts is unknown.
    */
  final case class Step[A](frames: Vector[A], next: Either[FrameError, FrameDecoder[A]])

  /** The arrays held here are never written to after they are made. */
  private enum State:
    case Length(known: Array[Byte])
    case Body(length: Int, parts: Vector[Array[Byte]], received: Int)

  private object State:
    val start: State = Length(Array.emptyByteArray)
