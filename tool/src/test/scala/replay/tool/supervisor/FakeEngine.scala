package replay.tool.supervisor

import replay.domain.{Path as _, *}
import replay.protocol.*
import replay.tool.supervisor.FakeScript.*

import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Path
import java.util.{Timer, TimerTask}
import scala.collection.mutable
import scala.concurrent.duration.{DurationInt, FiniteDuration}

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

  val counts: VerdictCounts =
    VerdictCounts(matched = 0, expectedMismatch = 0, mismatch = 3, couldNotReplay = 0, replayErrors = 0)
  val timings: HourTimings = HourTimings(waiting = 5.millis, replaying = 40.millis)
  val progress: AttemptProgress = AttemptProgress(runsDone = 1, runsTotal = Some(3))

  /** How long the second hour of `MovesSecondHour` keeps moving before either hour ends. */
  val secondHourMoves: FiniteDuration = 2.seconds
  private val MovingSteps = 20

  private val totalChanged =
    Differences.of(List(Difference(replay.domain.Path.state(List("total")), DifferenceKind.Changed)))
  val groups: List[HourGroup] = List(HourGroup(Reason.difference(totalChanged), runs = 3, first = Position(0, 0)))

  /** The runs of a replayed hour. They name their attempt, so a run that reached another attempt shows. */
  def nonMatchRuns(attempt: AttemptId): List[NonMatchRun] =
    List(0L, 1L, 2L).map(row => nonMatchRun(attempt, Position(file = 0, row)))

  /** Sent in two frames. */
  val coverage: Array[Byte] = Array[Byte](1, 2, 3, 4, 5)

  private def nonMatchRun(attempt: AttemptId, position: Position) =
    NonMatchRun(position, s"run-${attempt.number}-${position.row}", Reason.difference(totalChanged), totalChanged)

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
    val anyAttempt = AttemptId(java.util.UUID.randomUUID, Hour.parse("2026120109").get, number = 1)
    script match
      case NeverReady => idle()
      case ProtocolZero => wire.send(FromEngine.Ready(protocol = 0, adapterApi = 1))
      case ProgressFirst => wire.send(FromEngine.Progress(anyAttempt, runsDone = 1, runsTotal = 3))
      case GarbageFirst => wire.sendGarbage()
      case StartFails => wire.send(FromEngine.StartFailed(StartFailure.AdapterNotLoaded))
      case FloodsOutput =>
        flood()
        wire.send(FromEngine.Ready(Protocol.Version, adapterApi = 1))
      case _ => wire.send(FromEngine.Ready(Protocol.Version, adapterApi = 1))
    val hours = Hours(script, wire)
    while true do hours.handle(wire.receive())

  private final class Hours(script: FakeScript, wire: Wire):
    private var started = 0
    private var first = Option.empty[AttemptId]
    private val cancelled = mutable.ListBuffer.empty[AttemptId]

    def handle(frame: ToEngine): Unit = frame match
      case ToEngine.StartHour(attempt, _, _) =>
        started += 1
        first = first.orElse(Some(attempt))
        script match
          case Happy => replay(attempt, withCoverage = true)
          case WithoutCoverage => replay(attempt, withCoverage = false)
          case FloodsOutput =>
            flood()
            replay(attempt, withCoverage = true)
          case FailsHours => wire.send(FromEngine.HourFailed(attempt, HourFailure.NoExport))
          case LateFrames if cancelled.nonEmpty =>
            cancelled.foreach(stale =>
              wire.send(strayRun(stale), FromEngine.Coverage(stale, CoverageChunk(Array[Byte](9))))
            )
            replay(attempt, withCoverage = true)
            cancelled.foreach(stale => wire.send(hourDone(stale, coverageChunks = 1)))
          case Garbage =>
            wire.send(progressOf(attempt))
            wire.sendGarbage()
          case Oversize =>
            wire.send(progressOf(attempt))
            wire.sendLength(Protocol.MaxFrameBytes + 1)
          case GoesSilent =>
            wire.send(progressOf(attempt))
            idle()
          case MovesSecondHour if started == 2 =>
            for runsDone <- 1 to MovingSteps do
              wire.send(FromEngine.Progress(attempt, runsDone, runsTotal = MovingSteps))
              Thread.sleep((secondHourMoves / MovingSteps).toMillis)
            first.foreach(replay(_, withCoverage = true))
            replay(attempt, withCoverage = true)
          case Dies => dieAfterProgress(attempt)
          case DiesWithTwoHours if started == 2 => dieAfterProgress(attempt)
          case NotCountedYet => wire.send(FromEngine.Progress(attempt, runsDone = 0, runsTotal = 0))
          case _ => wire.send(progressOf(attempt))
      case ToEngine.CancelHour(attempt) =>
        script match
          case IgnoresCancel => ()
          case LateFrames =>
            cancelled += attempt
            wire.send(strayRun(attempt), FromEngine.HourCancelled(attempt))
          case _ => wire.send(FromEngine.HourCancelled(attempt))
      case ToEngine.Shutdown => halt(0)

    private def replay(attempt: AttemptId, withCoverage: Boolean): Unit =
      val (firstRuns, lastRuns) = nonMatchRuns(attempt).splitAt(2)
      val (firstBytes, lastBytes) = coverage.splitAt(3)
      wire.send(progressOf(attempt), FromEngine.NonMatchRuns(attempt, firstRuns))
      if withCoverage then wire.send(FromEngine.Coverage(attempt, CoverageChunk(firstBytes)))
      wire.send(FromEngine.NonMatchRuns(attempt, lastRuns))
      if withCoverage then wire.send(FromEngine.Coverage(attempt, CoverageChunk(lastBytes)))
      wire.send(hourDone(attempt, coverageChunks = if withCoverage then 2 else 0))

    private def dieAfterProgress(attempt: AttemptId): Unit =
      wire.send(progressOf(attempt))
      halt(1)

  private def progressOf(attempt: AttemptId) =
    FromEngine.Progress(attempt, progress.runsDone, progress.runsTotal.getOrElse(0))

  private def hourDone(attempt: AttemptId, coverageChunks: Int) =
    FromEngine.HourDone(attempt, counts, groups, RuleHits.none, coverageChunks, timings)

  private def strayRun(attempt: AttemptId) =
    FromEngine.NonMatchRuns(attempt, List(nonMatchRun(attempt, Position(file = 9, row = 9))))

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

    def sendGarbage(): Unit =
      sendLength(5)
      write("hello".getBytes)

    def sendLength(length: Int): Unit = write(ByteBuffer.allocate(Framing.LengthBytes).putInt(length).array)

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
