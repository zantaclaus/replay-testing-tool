package replay.engine.wire

import replay.engine.EngineThreads
import replay.protocol.{FromEngine, Framing}

import java.nio.ByteBuffer
import java.nio.channels.WritableByteChannel
import java.util.concurrent.{ArrayBlockingQueue, TimeUnit}
import scala.concurrent.duration.FiniteDuration

/** The one thread that writes to the socket, fed by a bounded queue: a tool that reads slowly slows the lanes down and
  * does not fill the heap. A write that fails ends the thread with the exception.
  */
private[engine] final class FrameWriter private (queue: ArrayBlockingQueue[Option[FromEngine]], thread: Thread):

  def send(frame: FromEngine): Unit = queue.put(Some(frame))

  /** Gives what was sent the time to reach the socket. Nothing can be sent after. */
  def drain(within: FiniteDuration): Unit =
    if queue.offer(None, within.toMillis, TimeUnit.MILLISECONDS) then thread.join(within.toMillis)

  /** Sends one more frame and drains. The frame is dropped when the tool does not make room for it in time. */
  def sendLast(frame: FromEngine, within: FiniteDuration): Unit =
    if queue.offer(Some(frame), within.toMillis, TimeUnit.MILLISECONDS) then drain(within)

private[engine] object FrameWriter:

  private val QueuedFrames = 64

  def start(channel: WritableByteChannel, threads: EngineThreads): FrameWriter =
    val queue = new ArrayBlockingQueue[Option[FromEngine]](QueuedFrames)
    val thread = threads.start("frame-writer"):
      Iterator.continually(queue.take()).takeWhile(_.isDefined).flatten.foreach(write(channel, _))
    new FrameWriter(queue, thread)

  private def write(channel: WritableByteChannel, frame: FromEngine): Unit =
    // Runs and coverage are cut into chunks far under the limit, so a frame over it is a fault of the engine.
    val bytes = Framing.encode(frame).fold(error => throw new IllegalStateException(error.toString), ByteBuffer.wrap)
    while bytes.hasRemaining do
      val _ = channel.write(bytes)
