package replay.tool.supervisor

import cats.effect.std.Queue
import cats.effect.{Deferred, IO, Outcome, Ref}
import cats.syntax.all.*
import replay.protocol.{AttemptId, FrameDecoder, Framing, FromEngine, Protocol, ToEngine}
import replay.tool.settings.ReplaySettings
import replay.tool.supervisor.EngineClient.{Ended, Running, State, Tracked}
import replay.tool.supervisor.HourOutcome.{JvmEnded, JvmLost}

import scala.concurrent.duration.FiniteDuration

/** The tool's side of protocol v1 for one replay JVM: which attempts it holds, and how each of them ends. */
private[supervisor] final class EngineClient private (
    state: Ref[IO, State],
    commands: Queue[IO, ToEngine],
    started: Deferred[IO, Unit],
    process: EngineProcess,
    settings: ReplaySettings
):

  def startHour(attempt: AttemptId, runTimeLimit: FiniteDuration, maxNonMatchRuns: Int): IO[HourAttempt] =
    (IO.deferred[HourOutcome], Queue.dropping[IO, Unit](1), IO.monotonic)
      .flatMapN: (outcome, moved, now) =>
        state
          .flatModify:
            case running: Running =>
              val inFlight = InFlight.started(runTimeLimit + settings.readDeadline, moved, outcome)
              val asked = commands.offer(ToEngine.StartHour(attempt, runTimeLimit, maxNonMatchRuns))
              (running.tracking(attempt, Tracked.Replaying(inFlight)).advanced(now), asked)
            case ended: Ended => (ended, outcome.complete(ended.how).void)
          .as(HourAttempt(progressOf(attempt), moved.take, outcome.get))

  /** Returns when the JVM has said the attempt's slot is free. A JVM that does not say so in time is ended. The wait is
    * not cancelled with its caller: a caller that gave up would leave a slot nobody frees, and the stop deadline ends
    * the wait anyway.
    */
  def cancel(attempt: AttemptId): IO[Unit] =
    IO.deferred[Unit]
      .flatMap: acknowledged =>
        state.flatModify:
          case running: Running =>
            running.replaying(attempt) match
              case Some(inFlight) =>
                val cancelling = running.tracking(attempt, Tracked.Cancelling(acknowledged))
                val asked =
                  inFlight.outcome.complete(HourOutcome.Cancelled) *> commands.offer(ToEngine.CancelHour(attempt))
                (cancelling, asked.as(acknowledged.get))
              case None => (running, IO.pure(IO.unit))
          case ended: Ended => (ended, IO.pure(IO.unit))
      .flatMap(_.timeoutTo(settings.stopDeadline, end(JvmLost(JvmLoss.CancelNotAcknowledged))))
      .uncancelable

  val ended: IO[Option[JvmEnded]] = state.get.map:
    case Ended(how) => Some(how)
    case _: Running => None

  /** Reader, writer, stall watchdog and process exit, raced: the first to end ends the JVM and every attempt it holds.
    * Each of them ends with a value whatever goes wrong, so no failure can leave an attempt waiting.
    */
  def supervise(accept: IO[EngineSocket]): IO[Unit] =
    val talk = accept
      .flatMap(socket => read(socket, FrameDecoder[FromEngine]).race(write(socket)).map(_.merge))
      .handleError(_ => JvmLost(JvmLoss.SocketClosed))
    talk
      .race(stalled)
      .map(_.merge)
      .race(process.exited.as(JvmLost(JvmLoss.Exited)))
      .map(_.merge)
      .guaranteeCase:
        case Outcome.Succeeded(how) => how.flatMap(end)
        case _ => end(JvmLost(JvmLoss.Stopped))
      .void

  /** Waits for `Ready`, or for the JVM to end. */
  val awaitStart: IO[Unit] = started.get.timeoutTo(settings.readyDeadline, end(JvmLost(JvmLoss.NotReady)))

  val shutdown: IO[Unit] = commands.offer(ToEngine.Shutdown) *> process.exited.timeoutTo(settings.stopDeadline, IO.unit)

  private def progressOf(attempt: AttemptId): IO[Option[AttemptProgress]] = state.get.map:
    case running: Running => running.replaying(attempt).flatMap(_.progress)
    case _: Ended => None

  private def end(how: JvmEnded): IO[Unit] =
    state.flatModify:
      case Running(_, attempts, _) =>
        val told = attempts.values.toList.traverse_ {
          case Tracked.Replaying(inFlight) => inFlight.outcome.complete(how).void
          case Tracked.Cancelling(acknowledged) => acknowledged.complete(()).void
        }
        (Ended(how), told *> started.complete(()) *> process.kill)
      case ended: Ended => (ended, IO.unit)

  private def read(socket: EngineSocket, decoder: FrameDecoder[FromEngine]): IO[JvmEnded] =
    socket.read.flatMap:
      case None => IO.pure(JvmLost(JvmLoss.SocketClosed))
      case Some(bytes) =>
        val step = decoder.feed(bytes)
        step.frames
          .collectFirstSomeM(receive)
          .flatMap:
            case Some(how) => IO.pure(how)
            case None => step.next.fold(_ => unreadable, read(socket, _))

  /** An older engine may send frames this tool cannot read, so an unreadable first frame is another protocol, not a
    * lost JVM.
    */
  private val unreadable: IO[JvmEnded] = state.get.map:
    case Running(false, _, _) => HourOutcome.ProtocolMismatch(None, Protocol.Version)
    case _ => JvmLost(JvmLoss.UnreadableFrame)

  private def write(socket: EngineSocket): IO[JvmEnded] =
    commands.take
      .flatMap(frame => Framing.encode(frame).traverse(socket.write))
      .iterateWhile(_.isRight)
      .attempt
      .as(JvmLost(JvmLoss.WriteFailed))

  private val stalled: IO[JvmEnded] =
    val standsStill = (state.get, IO.monotonic).mapN:
      case (running: Running, now) => running.stalled(now)
      case (_: Ended, _) => false
    (IO.sleep(settings.readDeadline / 10) *> standsStill).iterateUntil(identity).as(JvmLost(JvmLoss.Stalled))

  /** Some when the frame ends the JVM. A frame for an attempt that is not being replayed is dropped. */
  private def receive(frame: FromEngine): IO[Option[JvmEnded]] =
    IO.monotonic.flatMap: now =>
      state.flatModify:
        case starting @ Running(false, _, _) =>
          frame match
            case FromEngine.Ready(Protocol.Version, _) => (starting.copy(ready = true), started.complete(()).as(None))
            case FromEngine.Ready(other, _) =>
              (starting, IO.pure(Some(HourOutcome.ProtocolMismatch(Some(other), Protocol.Version))))
            case FromEngine.StartFailed(failure) => (starting, IO.pure(Some(HourOutcome.StartFailed(failure))))
            case _ => (starting, IO.pure(Some(HourOutcome.ProtocolMismatch(None, Protocol.Version))))
        case running: Running =>
          val (next, told) = received(running, frame, now)
          (next, told.as(None))
        case ended: Ended => (ended, IO.pure(None))

  private def received(running: Running, frame: FromEngine, now: FiniteDuration): (State, IO[Unit]) =
    def change(attempt: AttemptId)(to: InFlight => InFlight) =
      val next =
        running.replaying(attempt).fold(running)(inFlight => running.tracking(attempt, Tracked.Replaying(to(inFlight))))
      (next, IO.unit)
    def finish(attempt: AttemptId)(outcome: InFlight => HourOutcome) =
      running
        .replaying(attempt)
        .fold((running, IO.unit))(inFlight =>
          (running.without(attempt), inFlight.outcome.complete(outcome(inFlight)).void)
        )
    frame match
      case progress: FromEngine.Progress =>
        val latest = AttemptProgress.of(progress)
        // A `Progress` that says nothing new is not a sign of life.
        running.replaying(progress.attempt).filterNot(_.progress.contains(latest)) match
          case Some(inFlight) =>
            val further = running.tracking(progress.attempt, Tracked.Replaying(inFlight.copy(progress = Some(latest))))
            (further.advanced(now), inFlight.moved.offer(()).whenA(latest.runsTotal.isDefined))
          case None => (running, IO.unit)
      case FromEngine.NonMatchRuns(attempt, runs) =>
        change(attempt)(inFlight => inFlight.copy(nonMatchRuns = inFlight.nonMatchRuns ++ runs))
      case FromEngine.Coverage(attempt, chunk) =>
        change(attempt)(inFlight => inFlight.copy(coverage = inFlight.coverage :+ chunk))
      case done: FromEngine.HourDone => finish(done.attempt)(_.done(done))
      case FromEngine.HourFailed(attempt, failure) => finish(attempt)(_ => HourOutcome.Failed(failure))
      case FromEngine.HourCancelled(attempt) =>
        running.attempts.get(attempt) match
          case Some(Tracked.Cancelling(acknowledged)) => (running.without(attempt), acknowledged.complete(()).void)
          case _ => (running, IO.unit)
      case _: FromEngine.Ready | _: FromEngine.StartFailed => (running, IO.unit)

private[supervisor] object EngineClient:

  def apply(process: EngineProcess, settings: ReplaySettings): IO[EngineClient] =
    (IO.monotonic, Queue.unbounded[IO, ToEngine], IO.deferred[Unit]).flatMapN: (now, commands, started) =>
      IO.ref[State](Running(ready = false, Map.empty, advancedAt = now))
        .map(new EngineClient(_, commands, started, process, settings))

  private enum Tracked:
    case Replaying(inFlight: InFlight)

    /** `CancelHour` was sent; the slot is taken until `HourCancelled`. */
    case Cancelling(acknowledged: Deferred[IO, Unit])

  private sealed trait State

  /** @param ready
    *   whether `Ready` has come; until then the next frame must be it
    * @param advancedAt
    *   when an attempt was last started or the progress of one last moved
    */
  private final case class Running(ready: Boolean, attempts: Map[AttemptId, Tracked], advancedAt: FiniteDuration)
      extends State:

    def replaying(attempt: AttemptId): Option[InFlight] =
      attempts.get(attempt).collect { case Tracked.Replaying(inFlight) => inFlight }

    def tracking(attempt: AttemptId, tracked: Tracked): Running = copy(attempts = attempts.updated(attempt, tracked))

    def without(attempt: AttemptId): Running = copy(attempts = attempts - attempt)

    def advanced(now: FiniteDuration): Running = copy(advancedAt = now)

    /** The JVM as a whole stands still: no attempt it replays has moved for as long as the most patient of them allows.
      * One attempt alone may stand still for longer, because readers hand over in start order and a later hour waits
      * for an earlier one.
      */
    def stalled(now: FiniteDuration): Boolean =
      val replaying = attempts.values.collect { case Tracked.Replaying(inFlight) => inFlight.stallAfter }
      replaying.nonEmpty && now - advancedAt > replaying.max

  private final case class Ended(how: JvmEnded) extends State
