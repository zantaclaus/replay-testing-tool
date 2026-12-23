package replay.engine.wire

import replay.protocol.{FrameDecoder, ToEngine}

import java.nio.ByteBuffer
import java.nio.channels.ReadableByteChannel
import scala.annotation.tailrec

private[engine] object FrameReader:

  private val ReadBytes = 64 * 1024

  /** Hands every frame to `handle`, in order. Returns when the stream ends or holds what is not a frame. */
  def readAll(channel: ReadableByteChannel)(handle: ToEngine => Unit): Unit =
    val buffer = ByteBuffer.allocate(ReadBytes)

    @tailrec def read(decoder: FrameDecoder[ToEngine]): Unit =
      buffer.clear()
      if channel.read(buffer) >= 0 then
        val bytes = new Array[Byte](buffer.flip().remaining)
        buffer.get(bytes)
        val step = decoder.feed(bytes)
        step.frames.foreach(handle)
        step.next match
          case Right(next) => read(next)
          case Left(_) => ()

    read(FrameDecoder[ToEngine])
