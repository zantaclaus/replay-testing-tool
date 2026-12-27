package replay.tool.worker

import cats.effect.std.{Queue, Supervisor}
import cats.effect.{IO, Ref, Resource}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.protocol.AttemptId
import replay.tool.images.ImageFailure
import replay.tool.queue.*
import replay.tool.settings.{QueueSettings, ReplaySettings}
import replay.tool.supervisor.HourOutcome.JvmLost
import replay.tool.worker.Worker.State

import java.util.UUID
import scala.concurrent.duration.{Duration, FiniteDuration}

/** One instance's work on the queue: it binds to a replay, keeps hours of it in the replay JVM, and ends every attempt
  * in the queue the way it ended in the JVM.
  *
  * Whatever this instance holds in memory and stops renewing, the reaper of any instance takes back, so no failure here
  * leaves an hour behind.
  *
  * @param finalizeOne
  *   finalizes one replay whose hours have all ended, if there is one
  * @param pulse
  *   told of every turn of the loops that keep and take back leases
  * @param roomMade
  *   told whenever the replay JVM may have room for one more hour
  */
final class Worker private (
    queue: HourQueue,
    heartbeat: Heartbeat,
    reaper: Reaper,
    finalizeOne: IO[Boolean],
    jvm: BoundJvm,
    endings: AttemptEndings,
    replay: ReplaySettings,
    timing: QueueSettings,
    pulse: Pulse,
    seen: DatabaseWatch,
    state: Ref[IO, State],
    roomMade: Queue[IO, Unit]
):

  private val logger = Slf4jLogger.getLogger[IO]

  /** Works until cancelled. Cancelling it alone is what a crash does: the hours stay held until their leases run out.
    */
  val run: IO[Nothing] =
    Supervisor[IO](await = false).use: hours =>
      List(
        claiming(hours),
        Worker.every(timing.heartbeat)(tolerating(renewLeases) *> pulse.turn("heartbeat")),
        Worker.every(timing.poll)(tolerating(reap) *> pulse.turn("reaper")),
        Worker.every(timing.poll)(tolerating(finalizeOne.iterateWhile(identity).void))
      ).parSequence_ *> IO.never

  /** Stops working, then gives every hour back to the queue without spending an attempt, then stops the replay JVM. */
  private val shutdown: IO[Unit] =
    state.get.flatMap: current =>
      logger.info(s"shutting down with ${current.flights.all.size} hours in flight") *>
        current.flights.all.parTraverse_(giveBack) *>
        jvm.unbind

  /** Looks for work at every poll, and as soon as the replay JVM may have room for one more hour. */
  private def claiming(hours: Supervisor[IO]): IO[Nothing] =
    (tolerating(claimWhileThereIsRoom(hours)) *> roomMade.take.timeoutTo(timing.poll, IO.unit)).foreverM

  /** An error's message may quote a row or a frame, so only its class is logged. */
  private def tolerating(step: IO[Unit]): IO[Unit] =
    step.handleErrorWith(error => logger.warn(s"worker step failed: ${error.getClass.getName}"))

  private val reap: IO[Unit] = seen.mayJudgeLeases.ifM(seen.over(reaper.reap).void, IO.unit)

  private def claimWhileThereIsRoom(hours: Supervisor[IO]): IO[Unit] =
    nextStep.flatMap:
      case NextStep.Wait => IO.unit
      case NextStep.Unbind => jvm.unbind *> claimWhileThereIsRoom(hours)
      case NextStep.Claim =>
        claim.flatMap:
          // An hour that could not be started is back in the queue, and this instance waits before its next try.
          case Some(claimed) => replayHour(claimed, hours).ifM(claimWhileThereIsRoom(hours), IO.unit)
          // Nothing of this replay is left for this instance, so its JVM and its image are let go.
          case None => state.get.flatMap(current => jvm.unbind.whenA(current.flights.all.isEmpty))

  /** An hour the replay JVM has answered for takes no room in it: it is only being ended in the queue. */
  private def nextStep: IO[NextStep] =
    for
      current <- state.get
      now <- IO.monotonic
      jvmEnded <- jvm.ended
      held <- current.flights.all.flatTraverse:
        case _: Flight.Answered => IO.pure(Nil)
        case flight =>
          flight.progress.map(progress => List(NextStep.Held(flight.claimed.solo, progress.flatMap(_.unread))))
      jvmLost = jvmEnded.collect { case lost: JvmLost => lost }.isDefined
    yield NextStep.of(jvmLost, current.backOff.isOn(now), held, replay.hoursInFlight)

  /** An hour is held in memory from the moment it is held in the database, so that a shutdown gives it back. */
  private val claim: IO[Option[ClaimedHour]] =
    IO.uncancelable: _ =>
      state.get
        .flatMap(current => queue.claim(current.flights.all.map(_.claimed)))
        .flatTap(_.traverse_(claimed => changeFlights(_.holding(Flight.Starting(claimed)))))

  /** @return whether the hour got as far as the replay JVM. One that did not has gone back to the queue */
  private def replayHour(claimed: ClaimedHour, hours: Supervisor[IO]): IO[Boolean] =
    val attempt = claimed.attempt
    val started = jvm
      .to(attempt.replay)
      .flatMap:
        case Left(failure) =>
          val ended =
            if failure.retryable then notStarted(attempt, HourFailureCause.ImageUnavailable)
            else queue.imageUnavailable(attempt.replay)
          logger.warn(s"replay ${attempt.replay}: no image: $failure") *> ended.as(false)
        case Right((binding, steps)) => startInJvm(claimed, binding, steps, hours).as(true)
    started
      .handleErrorWith: error =>
        logger.warn(s"replay ${attempt.replay} hour ${attempt.hour.text}: not started: ${error.getClass.getName}") *>
          notStarted(attempt, HourFailureCause.JvmNotStarted).as(false)
      .flatTap(wasStarted => changeFlights(_.without(attempt)).unlessA(wasStarted))

  private def startInJvm(
      claimed: ClaimedHour,
      binding: Binding,
      steps: AttemptSteps,
      hours: Supervisor[IO]
  ): IO[Unit] =
    val attempt = claimed.attempt
    IO.uncancelable: _ =>
      binding.jvm
        .startHour(attempt, replay.runTimeLimit, replay.maxNonMatchRuns)
        .flatMap: inJvm =>
          val flight = Flight.InJvm(claimed, steps, inJvm, cancel = binding.jvm.cancel(attempt))
          // A Stop that came while the JVM was starting has taken the hour out of this instance's hands.
          state
            .modify: current =>
              if current.flights.get(attempt).isDefined then (current.change(_.holding(flight)), true)
              else (current, false)
            .ifM(hours.supervise(end(flight, binding)).void, flight.cancel)

  /** The hour did not get as far as the replay JVM. */
  private def notStarted(attempt: AttemptId, why: HourFailureCause): IO[Unit] =
    backOff(_.longer(_, _)) *> endings.notStarted(attempt, why)

  /** @param next the back-off after an attempt, from the one before it, the time now and the retry pause */
  private def backOff(next: (BackOff, FiniteDuration, FiniteDuration) => BackOff): IO[Unit] =
    IO.monotonic.flatMap: now =>
      state
        .modify: current =>
          val after = next(current.backOff, now, timing.retryPause)
          (current.copy(backOff = after), Option.when(after != current.backOff && after.isOn(now))(after))
        .flatMap(
          _.traverse_(after =>
            logger.warn(
              s"claims nothing for ${after.until.fold(0L)(until => (until - now).toMillis)} ms: attempts in a row that " +
                s"got no hour replayed: ${after.inARow}"
            )
          )
        )

  /** Waits for the attempt to end in the JVM and ends it in the queue. Once the JVM has answered, the queue is told
    * even when this instance is shutting down, so an hour that was replayed is not replayed again for that.
    *
    * There may be room for one more hour whenever the JVM says how far it is with the hour, when it has answered for
    * the hour, and when the hour has left this instance's hands.
    */
  private def end(flight: Flight.InJvm, binding: Binding): IO[Unit] =
    val attempt = flight.attempt
    val thereMayBeRoom = roomMade.tryOffer(()).void
    IO.uncancelable: poll =>
      val moved = flight.inJvm.moved *> changeFlights(_.begun(attempt)) *> thereMayBeRoom
      poll(moved.foreverM.background.surround(flight.inJvm.outcome)).flatMap: outcome =>
        // The back-off comes first: an hour that has been answered makes room for the next claim.
        state.get.flatMap(current => backOff(_.after(outcome, current.flights.hasBegun(attempt), _, _))) *>
          changeFlights(_.answered(attempt)) *> thereMayBeRoom *>
          endings
            .ended(attempt, flight.steps, binding, outcome)
            .guarantee(changeFlights(_.without(attempt)) *> thereMayBeRoom)

  /** An hour the heartbeat did not renew has lost its lease or was stopped: it is cancelled at once. */
  private val renewLeases: IO[Unit] =
    for
      flights <- state.get.map(_.flights.all)
      held <- flights.traverse: flight =>
        flight.progress.map: progress =>
          HeldHour(flight.attempt, progress.fold(0L)(_.runsDone), progress.flatMap(_.runsTotal))
      renewed <- seen.over(heartbeat.beat(held))
      _ <- flights.map(_.attempt).filterNot(renewed).parTraverse_(letGo)
    yield ()

  /** Whoever took the hour (a Stop, or the reaper) has ended its attempt in the queue, so only the JVM is left to tell.
    * The hour leaves this instance's hands first, so that whoever is starting it in the JVM cancels it there.
    */
  private def letGo(attempt: AttemptId): IO[Unit] =
    state
      .modify(current => (current.change(_.without(attempt)), current.flights.get(attempt)))
      .flatMap(_.traverse_(cancelInJvm))

  private def giveBack(flight: Flight): IO[Unit] =
    val steps = flight match
      case held: Flight.InJvm => held.steps
      case _: Flight.Starting | _: Flight.Answered => AttemptSteps.none
    cancelInJvm(flight) *> endings.released(flight.attempt, steps)

  private def cancelInJvm(flight: Flight): IO[Unit] = flight match
    case held: Flight.InJvm => held.cancel
    case _: Flight.Starting | _: Flight.Answered => IO.unit

  private def changeFlights(to: Flights => Flights): IO[Unit] = state.update(_.change(to))

object Worker:

  private final case class State(flights: Flights, backOff: BackOff):
    def change(to: Flights => Flights): State = copy(flights = to(flights))

  /** Begins a step every `interval`, however long the step before took, and at once after one that overran. A slow
    * heartbeat must not make the next one late as well: a lease allows for heartbeats missed, not for heartbeats that
    * drift.
    */
  private[worker] def every(interval: FiniteDuration)(step: IO[Unit]): IO[Nothing] =
    (IO.monotonic, step, IO.monotonic)
      .flatMapN((began, _, ended) => IO.sleep((interval - (ended - began)).max(Duration.Zero)))
      .foreverM

  /** @param bind
    *   the replay JVM for a replay, or why its image could not be had
    */
  def create(
      queue: HourQueue,
      heartbeat: Heartbeat,
      reaper: Reaper,
      finalizeOne: IO[Boolean],
      bind: UUID => Resource[IO, Either[ImageFailure, Binding]],
      replay: ReplaySettings,
      timing: QueueSettings,
      pulse: Pulse
  ): IO[Worker] =
    val endings = AttemptEndings(queue)
    (
      BoundJvm.create(bind),
      DatabaseWatch.create(timing.lease),
      IO.ref(State(Flights.none, BackOff.none)),
      Queue.dropping[IO, Unit](1)
    ).mapN(new Worker(queue, heartbeat, reaper, finalizeOne, _, endings, replay, timing, pulse, _, _, _))

  /** A worker that works for as long as the resource is held and shuts down in order when it is released. */
  def resource(worker: Worker): Resource[IO, Unit] =
    Resource.onFinalize(worker.shutdown) *> worker.run.background.void
