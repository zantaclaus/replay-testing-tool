package replay.tool.supervisor

import cats.effect.std.Queue
import cats.effect.{Deferred, IO, Outcome, Ref}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.protocol.{AttemptId, FrameDecoder, Framing, FromEngine, Protocol, ToEngine}
import replay.tool.settings.ReplaySettings
import replay.tool.supervisor.HourOutcome.{JvmEnded, JvmLost, ProtocolMismatch, StartFailed}
import replay.tool.supervisor.JvmState.{Ended, Reaction, Running, Tracked}

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The tool's side of protocol v1 for one replay JVM: it asks for hours, reads the answers into the [[JvmState]] and
  * tells every attempt how it ended.
  */
private[supervisor] final class EngineClient private (
    state: Ref[IO, JvmState],
    commands: Queue[IO, ToEngine],
    started: Deferred[IO, Unit],
    process: EngineProcess,
    settings: ReplaySettings
):

  private val logger = Slf4jLogger.getLogger[IO]

  /** A lane replays its first run twice, the first time to warm up, and says nothing of that. So a healthy JVM may
    * stand still for two run time limits.
    */
  def startHour(attempt: AttemptId, runTimeLimit: FiniteDuration, maxNonMatchRuns: Int): IO[HourAttempt] =
    (IO.deferred[HourOutcome], Queue.dropping[IO, Unit](1), IO.monotonic)
      .flatMapN: (outcome, moved, now) =>
        state
          .flatModify:
            case running: Running =>
              val inFlight = InFlight.started(runTimeLimit * 2 + settings.readDeadline, moved, outcome)
              val asked = commands.offer(ToEngine.StartHour(attempt, runTimeLimit, maxNonMatchRuns))
              (running.started(attempt, inFlight, now), asked)
            case ended: Ended => (ended, outcome.complete(ended.ofLaterHour).void)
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
                val asked =
                  inFlight.outcome.complete(HourOutcome.Cancelled) *> commands.offer(ToEngine.CancelHour(attempt))
                (running.cancelling(attempt, acknowledged), asked.as(acknowledged.get))
              case None => (running, IO.pure(IO.unit))
          case ended: Ended => (ended, IO.pure(IO.unit))
      .flatMap(_.timeoutTo(settings.stopDeadline, lost(JvmLost(JvmLoss.CancelNotAcknowledged))))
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
      .flatMap(orExited)
      .race(process.exited.map(code => JvmLost(JvmLoss.Exited(code))))
      .map(_.merge)
      .guaranteeCase:
        case Outcome.Succeeded(how) => how.flatMap(lost)
        case _ => lost(JvmLost(JvmLoss.Stopped))
      .void

  /** A JVM that dies closes its connection first, and only its exit code says why it died. */
  private def orExited(how: JvmEnded): IO[JvmEnded] = how match
    case JvmLost(JvmLoss.SocketClosed) =>
      process.exited.map(code => JvmLost(JvmLoss.Exited(code))).timeoutTo(EngineClient.ExitFollows, IO.pure(how))
    case _ => IO.pure(how)

  /** Waits for `Ready`, or for the JVM to end. */
  val awaitStart: IO[Unit] = started.get.timeoutTo(settings.readyDeadline, lost(JvmLost(JvmLoss.NotReady)))

  /** Tells the attempts still held that the tool stopped them, and then the JVM to go, so that what they hear does not
    * hang on how the JVM goes. Returns when it has gone or at the stop deadline.
    */
  val shutdown: IO[Unit] =
    end(JvmLost(JvmLoss.Stopped), andThen = commands.offer(ToEngine.Shutdown)) *>
      process.exited.void.timeoutTo(settings.stopDeadline, IO.unit)

  private def progressOf(attempt: AttemptId): IO[Option[AttemptProgress]] = state.get.map:
    case running: Running => running.replaying(attempt).flatMap(_.progress)
    case _: Ended => None

  private def lost(how: JvmEnded): IO[Unit] = end(how, andThen = process.kill)

  /** Does nothing to a JVM that has ended already. */
  private def end(how: JvmEnded, andThen: IO[Unit]): IO[Unit] =
    state.flatModify:
      case running: Running =>
        val told = running.attempts.values.toList.traverse_ {
          case Tracked.Replaying(inFlight) => inFlight.outcome.complete(how).void
          case Tracked.Cancelling(acknowledged) => acknowledged.complete(()).void
        }
        (Ended(how), told *> started.complete(()) *> andThen)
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
    case Running(false, _, _) => ProtocolMismatch(None, Protocol.Version)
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

  /** Some when the frame ends the JVM. */
  private def receive(frame: FromEngine): IO[Option[JvmEnded]] =
    IO.monotonic.flatMap: now =>
      state.flatModify:
        case running: Running =>
          val (next, reaction) = running.received(frame, now)
          (next, react(reaction))
        case ended: Ended => (ended, IO.none)

  private def react(reaction: Reaction): IO[Option[JvmEnded]] = reaction match
    case Reaction.Nothing => IO.none
    case Reaction.Started => started.complete(()) *> IO.none
    case Reaction.Moved(inFlight) => inFlight.moved.offer(()) *> IO.none
    case Reaction.AttemptEnded(inFlight, outcome) => inFlight.outcome.complete(outcome) *> IO.none
    case Reaction.SlotFree(acknowledged) => acknowledged.complete(()) *> IO.none
    case Reaction.ThreadFailed(thread, exception) =>
      logger.error(s"the replay JVM ends: its thread $thread failed: $exception") *> IO.none
    case Reaction.Ends(how @ StartFailed(failure, fault)) =>
      logger
        .error(s"the replay JVM cannot replay: ${(failure.word :: fault.map(_.text).toList).mkString(": ")}")
        .as(Some(how))
    case Reaction.Ends(how) => IO.pure(Some(how))

private[supervisor] object EngineClient:

  /** How long after its connection a process that is ending may take to be gone. */
  private val ExitFollows = 1.second

  def apply(process: EngineProcess, settings: ReplaySettings): IO[EngineClient] =
    (IO.monotonic, Queue.unbounded[IO, ToEngine], IO.deferred[Unit]).flatMapN: (now, commands, started) =>
      IO.ref[JvmState](JvmState.starting(now)).map(new EngineClient(_, commands, started, process, settings))
