package replay.tool.supervisor

import cats.effect.std.Queue
import cats.effect.{Deferred, IO, Resource}
import cats.syntax.all.*
import replay.protocol.{FrameDecoder, Framing, FromEngine, Protocol, ToEngine}
import replay.tool.settings.ReplaySettings

import java.io.IOException

/** The engine's side of a replay JVM that a test plays itself, frame by frame, with no process and no socket, so that
  * it can run on a clock only the program moves.
  *
  * @param received
  *   the next frame the tool sent, waited for
  * @param killed
  *   whether the tool killed the process
  */
final class EngineInMemory private (
    output: Queue[IO, Option[Array[Byte]]],
    exitCode: Deferred[IO, Int],
    val received: IO[ToEngine],
    val killed: IO[Boolean]
):

  def send(frames: FromEngine*): IO[Unit] =
    frames.toList.traverse_(frame => IO.fromOption(Framing.encode(frame).toOption)(AssertionError()).flatMap(sendBytes))

  def sendBytes(bytes: Array[Byte]): IO[Unit] = output.offer(Some(bytes))

  /** Closes the connection, as a process does that ends, and then ends. */
  def exits(code: Int): IO[Unit] = output.offer(None) *> exitCode.complete(code).void

object EngineInMemory:

  val ready: FromEngine = FromEngine.Ready(Protocol.Version, adapterApi = 1)

  /** @param first
    *   plays what the engine does before the tool hands the JVM out
    * @param takesFrames
    *   false for a connection that fails every write
    */
  def start(
      settings: ReplaySettings,
      first: EngineInMemory => IO[Unit] = _.send(ready),
      takesFrames: Boolean = true
  ): Resource[IO, (ReplayJvm, EngineInMemory)] =
    for
      output <- Resource.eval(Queue.unbounded[IO, Option[Array[Byte]]])
      input <- Resource.eval(Queue.unbounded[IO, ToEngine])
      exitCode <- Resource.eval(IO.deferred[Int])
      killed <- Resource.eval(IO.ref(false))
      engine = EngineInMemory(output, exitCode, input.take, killed.get)
      _ <- Resource.eval(first(engine))
      socket = EngineSocket(
        read = output.take,
        write = bytes =>
          if takesFrames then FrameDecoder[ToEngine].feed(bytes).frames.toList.traverse_(input.offer)
          else IO.raiseError(IOException("the connection is gone"))
      )
      process = EngineProcess(exitCode.get, kill = killed.set(true) *> exitCode.complete(137).void)
      jvm <- ReplayJvm.over(IO.pure(socket), process, settings)
    yield (jvm, engine)
