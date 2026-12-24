package replay.tool.worker

import cats.effect.std.{Queue, Supervisor}
import cats.effect.{IO, Ref, Resource}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.protocol.AttemptId
import replay.tool.images.ImageFailure
import replay.tool.queue.{AttemptSteps, ClaimedHour, Heartbeat, HeldHour, HourQueue, HourResult, Reaper}
import replay.tool.settings.{QueueSettings, ReplaySettings}
import replay.tool.supervisor.HourOutcome.*
import replay.tool.supervisor.{AttemptProgress, HourAttempt, HourOutcome}
import replay.tool.worker.Worker.{Bound, Flight, State}

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** One instance's work on the queue: it binds to a replay, keeps hours of it in the replay JVM, and ends every attempt
  * in the queue the way it ended in the JVM.
  *
  * Whatever this instance holds in memory and stops renewing, the reaper of any instance takes back, so no failure here
  * has to be made up for here.
  *
  * @param bind
  *   the replay JVM for a replay, or why its image could not be had
  * @param finalizeOne
  *   finalizes one replay whose hours have all ended, if there is one
  */
final class Worker private (
    queue: HourQueue,
    heartbeat: Heartbeat,
    reaper: Reaper,
    finalizeOne: IO[Boolean],
    bind: UUID => Resource[IO, Either[ImageFailure, Binding]],
    replay: ReplaySettings,
    timing: QueueSettings,
    state: Ref[IO, State],
    hourEnded: Queue[IO, Unit]
):

  private val logger = Slf4jLogger.getLogger[IO]

  /** Works until cancelled. Cancelling it alone is what a crash does: the hours stay held until their leases run out.
    */
  val run: IO[Nothing] =
    Supervisor[IO](await = false).use: hours =>
      List(
        claiming(hours),
        every(timing.heartbeat)(renewLeases),
        every(timing.poll)(reaper.reap.void),
        every(timing.poll)(finalizeOne.iterateWhile(identity).void)
      ).parSequence_ *> IO.never

  /** Stops working, then gives every hour back to the queue without spending an attempt, then stops the replay JVM. */
  private val shutdown: IO[Unit] =
    state.get.flatMap: current =>
      current.flights.values.toList.parTraverse_(flight => stopInJvm(current.bound, flight) *> release(flight)) *>
        unbind

  private def every(interval: FiniteDuration)(step: IO[Unit]): IO[Nothing] =
    (tolerating(step) *> IO.sleep(interval)).foreverM

  /** Looks for work at every poll, and as soon as an hour of its own has ended: that is when there is room. */
  private def claiming(hours: Supervisor[IO]): IO[Nothing] =
    (tolerating(claimWhileThereIsRoom(hours)) *> hourEnded.take.timeoutTo(timing.poll, IO.unit)).foreverM

  /** An error's message may quote a row or a frame, so only its class is logged. */
  private def tolerating(step: IO[Unit]): IO[Unit] =
    step.handleErrorWith(error => logger.warn(s"worker step failed: ${error.getClass.getName}"))

  private def claimWhileThereIsRoom(hours: Supervisor[IO]): IO[Unit] =
    nextStep.flatMap:
      case NextStep.Wait => IO.unit
      case NextStep.Unbind => unbind *> claimWhileThereIsRoom(hours)
      case NextStep.Claim =>
        claim.flatMap:
          case Some(claimed) => replayHour(claimed, hours) *> claimWhileThereIsRoom(hours)
          // Nothing of this replay is left for this instance, so its JVM and its image are let go.
          case None => state.get.flatMap(current => unbind.whenA(current.flights.isEmpty))

  private def nextStep: IO[NextStep] =
    for
      current <- state.get
      jvmEnded <- current.bound.flatTraverse(_.binding.jvm.ended)
      held <- current.flights.values.toList.traverse: flight =>
        flight.progress.map: progress =>
          val unread = progress.filter(_.runsTotal > 0).map(counted => counted.runsTotal - counted.runsDone)
          NextStep.Held(flight.claimed.solo, unread)
      jvmLost = jvmEnded.collect { case lost: JvmLost => lost }.isDefined
    yield NextStep.of(jvmLost, held, replay.hoursInFlight)

  /** An hour is held in memory from the moment it is held in the database, so that a shutdown gives it back. */
  private val claim: IO[Option[ClaimedHour]] =
    IO.uncancelable: _ =>
      state.get
        .flatMap(current => queue.claim(current.flights.values.toList.map(_.claimed)))
        .flatTap(_.traverse_(claimed => state.update(_.holding(Flight(claimed, AttemptSteps.none, None)))))

  private def replayHour(claimed: ClaimedHour, hours: Supervisor[IO]): IO[Unit] =
    val attempt = claimed.attempt
    val started = boundTo(attempt.replay).flatMap:
      case Left(failure) =>
        logger.warn(s"replay ${attempt.replay}: no image: $failure") *>
          queue.imageUnavailable(attempt, failure.retryable, AttemptSteps.none) *> state.update(_.without(attempt))
      case Right((binding, steps)) =>
        IO.uncancelable: _ =>
          binding.jvm
            .startHour(attempt, replay.runTimeLimit, replay.maxNonMatchRuns)
            .flatMap: inJvm =>
              val flight = Flight(claimed, steps, Some(inJvm))
              // A Stop that came while the JVM was starting has taken the hour out of this instance's hands.
              state
                .modify: current =>
                  if current.flights.contains(attempt) then (current.holding(flight), true) else (current, false)
                .ifM(hours.supervise(end(flight, binding)).void, binding.jvm.cancel(attempt))
    started.handleErrorWith: error =>
      logger.warn(s"replay ${attempt.replay} hour ${attempt.hour.text}: not started: ${error.getClass.getName}") *>
        release(Flight(claimed, AttemptSteps.none, None)) *> state.update(_.without(attempt))

  /** The binding to replay an hour of this replay on, with the steps the hour's attempt took to get it. */
  private def boundTo(replay: UUID): IO[Either[ImageFailure, (Binding, AttemptSteps)]] =
    state.get.flatMap: current =>
      current.bound match
        case Some(bound) if bound.replay == replay => IO.pure(Right((bound.binding, Binding.runningSteps)))
        case _ =>
          unbind *> IO.uncancelable: poll =>
            poll(bind(replay).allocated).flatMap:
              case (Right(binding), release) =>
                state
                  .update(_.copy(bound = Some(Bound(replay, binding, release))))
                  .as(Right((binding, binding.startSteps)))
              case (Left(failure), release) => release.as(Left(failure))

  private val unbind: IO[Unit] =
    IO.uncancelable(_ => state.getAndUpdate(_.copy(bound = None)).flatMap(_.bound.traverse_(_.release)))

  /** Waits for the attempt to end in the JVM and ends it in the queue. Once the JVM has answered, the queue is told
    * even when this instance is shutting down, so an hour that was replayed is not replayed again for that.
    */
  private def end(flight: Flight, binding: Binding): IO[Unit] =
    val attempt = flight.claimed.attempt
    IO.uncancelable: poll =>
      poll(flight.attempt.traverse(_.outcome)).flatMap: outcome =>
        outcome
          .traverse_(inQueue(attempt, flight.steps, binding, _))
          .handleErrorWith: error =>
            logger.warn(s"replay ${attempt.replay} hour ${attempt.hour.text}: not ended: ${error.getClass.getName}")
          .guarantee(state.update(_.without(attempt)) *> hourEnded.tryOffer(()).void)

  private def inQueue(attempt: AttemptId, steps: AttemptSteps, binding: Binding, outcome: HourOutcome): IO[Unit] =
    outcome match
      case done: Done =>
        val result =
          HourResult(done.counts, done.groups, done.nonMatchRuns, done.ruleHits, binding.coverage(done.coverage))
        queue.save(attempt, result, steps.copy(engine = Some(done.timings))).void
      case Failed(failure) => queue.fail(attempt, failure, steps).void
      // Whoever cancelled the attempt ends it: the heartbeat as stopped, the shutdown as released.
      case Cancelled => IO.unit
      case JvmLost(cause) =>
        logger.warn(s"replay ${attempt.replay} hour ${attempt.hour.text}: replay JVM lost: $cause") *>
          queue.jvmLost(attempt, steps).void
      case StartFailed(failure) =>
        logger.warn(s"replay ${attempt.replay}: replay JVM cannot start: ${failure.word}") *>
          queue.startFailed(attempt.replay, failure)
      case mismatch: ProtocolMismatch =>
        logger.error(s"replay ${attempt.replay}: ${mismatch.message}") *> queue.protocolMismatch(attempt, steps).void

  /** An hour the heartbeat did not renew has lost its lease or was stopped: it is cancelled at once. */
  private val renewLeases: IO[Unit] =
    for
      flights <- state.get.map(_.flights.values.toList)
      held <- flights.traverse: flight =>
        flight.progress.map: progress =>
          HeldHour(flight.claimed.attempt, progress.fold(0L)(_.runsDone), progress.map(_.runsTotal).filter(_ > 0))
      renewed <- heartbeat.beat(held)
      _ <- flights.map(_.claimed.attempt).filterNot(renewed).parTraverse_(letGo)
    yield ()

  /** The hour leaves this instance's hands first, so that whoever is starting it in the JVM cancels it there. */
  private def letGo(attempt: AttemptId): IO[Unit] =
    state
      .modify(current => (current.without(attempt), current.flights.get(attempt).map((current.bound, _))))
      .flatMap(_.traverse_ : (bound, flight) =>
        stopInJvm(bound, flight) *> queue.stopped(attempt, flight.steps).void)

  private def stopInJvm(bound: Option[Bound], flight: Flight): IO[Unit] =
    bound.traverse_(_.binding.jvm.cancel(flight.claimed.attempt)).whenA(flight.attempt.isDefined)

  private def release(flight: Flight): IO[Unit] =
    queue
      .release(flight.claimed.attempt, flight.steps)
      .void
      .handleErrorWith(error => logger.warn(s"an hour was not given back: ${error.getClass.getName}"))

object Worker:

  /** @param attempt none from the claim until the replay JVM has been asked for the hour */
  private final case class Flight(claimed: ClaimedHour, steps: AttemptSteps, attempt: Option[HourAttempt]):
    def progress: IO[Option[AttemptProgress]] = attempt.flatTraverse(_.progress)

  private final case class Bound(replay: UUID, binding: Binding, release: IO[Unit])

  /** @param flights the hours this instance holds, all of the replay it is bound to or about to be */
  private final case class State(bound: Option[Bound], flights: Map[AttemptId, Flight]):
    def holding(flight: Flight): State = copy(flights = flights.updated(flight.claimed.attempt, flight))
    def without(attempt: AttemptId): State = copy(flights = flights - attempt)

  def create(
      queue: HourQueue,
      heartbeat: Heartbeat,
      reaper: Reaper,
      finalizeOne: IO[Boolean],
      bind: UUID => Resource[IO, Either[ImageFailure, Binding]],
      replay: ReplaySettings,
      timing: QueueSettings
  ): IO[Worker] =
    (IO.ref(State(None, Map.empty)), Queue.dropping[IO, Unit](1))
      .mapN(new Worker(queue, heartbeat, reaper, finalizeOne, bind, replay, timing, _, _))

  /** A worker that works for as long as the resource is held and shuts down in order when it is released. */
  def resource(worker: Worker): Resource[IO, Unit] =
    Resource.onFinalize(worker.shutdown) *> worker.run.background.void
