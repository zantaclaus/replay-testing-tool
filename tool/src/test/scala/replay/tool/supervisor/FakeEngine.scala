package replay.tool.supervisor

import replay.protocol.*
import replay.tool.supervisor.FakeScript.*

import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Path
import java.util.{Timer, TimerTask}
import scala.collection.mutable
import scala.concurrent.duration.DurationInt

/** Stands in for the engine: a main class the tests start as a real child JVM. It connects to the socket and plays a
  * [[FakeScript]].
  */
object FakeEngine:

  /** Started with the flags of a real replay JVM, so that a flag this JDK refuses fails the tests. */
  def command(script: FakeScript, socket: Path): List[String] =
    List(JvmCommand.java, "-Xmx64m") ++ JvmCommand.safetyFlags ++
      List(
        "-cp",
        System.getProperty("java.class.path"),
        "replay.tool.supervisor.FakeEngine",
        script.toString,
        socket.toString
      )

  private val SelfDestruct = 2.minutes
  private val FloodBytes = 4 * 1024 * 1024

  def main(args: Array[String]): Unit =
    // A test that fails to kill its engine must not leave it on the machine for good.
    Timer(true).schedule(
      new TimerTask:
        def run(): Unit = halt(3)
      ,
      SelfDestruct.toMillis
    )
    FakeScript.valueOf(args(0)) match
      case DiesBeforeReady => halt(1)
      case script => play(script, Wire(SocketChannel.open(UnixDomainSocketAddress.of(args(1)))))

  private def play(script: FakeScript, wire: Wire): Unit =
    script match
      case StartFails => wire.send(FromEngine.StartFailed(StartFailure.AdapterNotLoaded, fault = None))
      case FloodsOutput =>
        flood()
        wire.send(FromEngine.Ready(Protocol.Version, adapterApi = 1))
      case _ => wire.send(FromEngine.Ready(Protocol.Version, adapterApi = 1))
    if script == GoesSilent then idle()
    while true do handle(script, wire, wire.receive())

  private def handle(script: FakeScript, wire: Wire, frame: ToEngine): Unit = frame match
    case ToEngine.StartHour(attempt, _, _) =>
      script match
        case Dies => halt(1)
        case IgnoresCancel => ()
        case FloodsOutput =>
          flood()
          wire.send(ReplayedHour.frames(attempt)*)
        case _ => wire.send(ReplayedHour.frames(attempt)*)
    case ToEngine.CancelHour(attempt) =>
      if script != IgnoresCancel then wire.send(FromEngine.HourCancelled(attempt))
    case ToEngine.Shutdown => halt(0)

  private def flood(): Unit =
    val line = "x" * 1024
    for _ <- 1 to FloodBytes / line.length do
      System.out.println(line)
      System.err.println(line)

  private def idle(): Nothing =
    Thread.sleep(SelfDestruct.toMillis)
    halt(3)

  private def halt(status: Int): Nothing =
    Runtime.getRuntime.halt(status)
    throw IllegalStateException("halted")

  private final class Wire(channel: SocketChannel):
    private var decoder = FrameDecoder[ToEngine]
    private val received = mutable.Queue.empty[ToEngine]

    def send(frames: FromEngine*): Unit =
      frames.foreach(frame => write(Framing.encode(frame).fold(_ => halt(2), identity)))

    /** The next frame from the tool. Like the engine, it halts when the tool is gone. */
    def receive(): ToEngine =
      while received.isEmpty do
        val buffer = ByteBuffer.allocate(4096)
        val count = channel.read(buffer)
        if count < 0 then halt(0)
        val step = decoder.feed(buffer.array.take(count))
        received ++= step.frames
        decoder = step.next.fold(_ => halt(2), identity)
      received.dequeue()

    private def write(bytes: Array[Byte]): Unit =
      val buffer = ByteBuffer.wrap(bytes)
      while buffer.hasRemaining do channel.write(buffer): Unit
