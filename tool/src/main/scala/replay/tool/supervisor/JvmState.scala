package replay.tool.supervisor

import cats.effect.{Deferred, IO}
import replay.protocol.{AttemptId, FromEngine, Protocol}
import replay.tool.supervisor.HourOutcome.{JvmEnded, JvmLost, ProtocolMismatch}

import scala.concurrent.duration.FiniteDuration

/** What the tool knows of one replay JVM. It is changed by pure steps; what a step calls for is done by whoever holds
  * the state, as [[JvmState.Reaction]] says.
  */
private[supervisor] sealed trait JvmState

private[supervisor] object JvmState:

  def starting(now: FiniteDuration): Running = Running(ready = false, Map.empty, advancedAt = now)

  /** An attempt that takes a slot of the JVM. */
  enum Tracked:
    case Replaying(inFlight: InFlight)

    /** `CancelHour` was sent; the slot is taken until `HourCancelled`. */
    case Cancelling(acknowledged: Deferred[IO, Unit])

  /** What a frame calls for, once the state it led to is in place. */
  enum Reaction:
    case Nothing
    case Started
    case Moved(inFlight: InFlight)
    case AttemptEnded(inFlight: InFlight, outcome: HourOutcome)
    case SlotFree(acknowledged: Deferred[IO, Unit])

    /** Only logged: the JVM exits next, and that ends its attempts. */
    case ThreadFailed(thread: String, exception: String)
    case Ends(how: JvmEnded)

  /** @param ready
    *   whether `Ready` has come; until then the next frame must be it
    * @param advancedAt
    *   when an attempt was last started or the progress of one last moved
    */
  final case class Running(ready: Boolean, attempts: Map[AttemptId, Tracked], advancedAt: FiniteDuration)
      extends JvmState:

    def replaying(attempt: AttemptId): Option[InFlight] =
      attempts.get(attempt).collect { case Tracked.Replaying(inFlight) => inFlight }

    def started(attempt: AttemptId, inFlight: InFlight, now: FiniteDuration): Running =
      tracking(attempt, Tracked.Replaying(inFlight)).copy(advancedAt = now)

    def cancelling(attempt: AttemptId, acknowledged: Deferred[IO, Unit]): Running =
      tracking(attempt, Tracked.Cancelling(acknowledged))

    /** The JVM as a whole stands still: no attempt it replays has moved for as long as the most patient of them allows.
      * One attempt alone may stand still for longer, because readers hand over in start order and a later hour waits
      * for an earlier one.
      */
    def stalled(now: FiniteDuration): Boolean =
      val replaying = attempts.values.collect { case Tracked.Replaying(inFlight) => inFlight.stallAfter }
      replaying.nonEmpty && now - advancedAt > replaying.max

    /** After a frame. One for an attempt that is not being replayed changes nothing. */
    def received(frame: FromEngine, now: FiniteDuration): (Running, Reaction) =
      frame match
        case FromEngine.EngineFailed(thread, exception) => (this, Reaction.ThreadFailed(thread, exception))
        case _ if !ready => first(frame)
        case progress: FromEngine.Progress => advanced(progress, now)
        case FromEngine.NonMatchRuns(attempt, runs) =>
          (changed(attempt)(inFlight => inFlight.copy(nonMatchRuns = inFlight.nonMatchRuns ++ runs)), Reaction.Nothing)
        case FromEngine.Coverage(attempt, chunk) =>
          (changed(attempt)(inFlight => inFlight.copy(coverage = inFlight.coverage :+ chunk)), Reaction.Nothing)
        case done: FromEngine.HourDone => finished(done.attempt)(_.done(done))
        case FromEngine.HourFailed(attempt, failure, exception) =>
          finished(attempt)(_ => HourOutcome.Failed(failure, exception))
        case FromEngine.HourCancelled(attempt) =>
          attempts.get(attempt) match
            case Some(Tracked.Cancelling(acknowledged)) => (without(attempt), Reaction.SlotFree(acknowledged))
            case _ => (this, Reaction.Nothing)
        case _: FromEngine.Ready | _: FromEngine.StartFailed => (this, Reaction.Nothing)

    private def first(frame: FromEngine): (Running, Reaction) = frame match
      case FromEngine.Ready(Protocol.Version, _) => (copy(ready = true), Reaction.Started)
      case FromEngine.Ready(other, _) => (this, Reaction.Ends(ProtocolMismatch(Some(other), Protocol.Version)))
      case FromEngine.StartFailed(failure, fault) => (this, Reaction.Ends(HourOutcome.StartFailed(failure, fault)))
      case _ => (this, Reaction.Ends(ProtocolMismatch(None, Protocol.Version)))

    /** A `Progress` that says nothing new is not a sign of life. */
    private def advanced(progress: FromEngine.Progress, now: FiniteDuration): (Running, Reaction) =
      val latest = AttemptProgress.of(progress)
      replaying(progress.attempt).filterNot(_.progress.contains(latest)) match
        case Some(inFlight) =>
          val further = started(progress.attempt, inFlight.copy(progress = Some(latest)), now)
          (further, if latest.runsTotal.isDefined then Reaction.Moved(inFlight) else Reaction.Nothing)
        case None => (this, Reaction.Nothing)

    private def finished(attempt: AttemptId)(outcome: InFlight => HourOutcome): (Running, Reaction) =
      replaying(attempt).fold((this, Reaction.Nothing)): inFlight =>
        (without(attempt), Reaction.AttemptEnded(inFlight, outcome(inFlight)))

    private def changed(attempt: AttemptId)(to: InFlight => InFlight): Running =
      replaying(attempt).fold(this)(inFlight => tracking(attempt, Tracked.Replaying(to(inFlight))))

    private def tracking(attempt: AttemptId, tracked: Tracked): Running =
      copy(attempts = attempts.updated(attempt, tracked))

    private def without(attempt: AttemptId): Running = copy(attempts = attempts - attempt)

  final case class Ended(how: JvmEnded) extends JvmState:

    def ofLaterHour: HourOutcome = how match
      case JvmLost(cause) => HourOutcome.NotStarted(cause)
      case other => other
