package replay.tool.worker

import cats.effect.{Deferred, IO, Ref, Resource}
import cats.syntax.all.*
import replay.domain.{RuleHits, VerdictCounts}
import replay.protocol.{AttemptId, HourTimings}
import replay.tool.images.ImageFailure
import replay.tool.queue.HourCoverage
import replay.tool.supervisor.HourOutcome.{Cancelled, Done, JvmEnded, JvmLost, NotStarted}
import replay.tool.supervisor.{AttemptProgress, HourAttempt, HourOutcome, JvmLoss, ReplayJvm}
import replay.tool.worker.FakeJvms.{Said, Seen}

import java.util.UUID
import scala.concurrent.duration.DurationInt

/** Replay JVMs that live in the test. Each ends an hour the way the script says unless the hour is cancelled first,
  * stays ended once the script has ended it, and says of every hour that all its runs are read unless the test has it
  * say otherwise.
  *
  * @param starting
  *   what a JVM waits for before it is up
  */
final class FakeJvms private (
    script: AttemptId => IO[HourOutcome],
    withoutData: HourCoverage,
    said: Said,
    starting: IO[Unit],
    seen: Ref[IO, Seen]
):

  val whatWasAsked: IO[Seen] = seen.get

  val bind: UUID => Resource[IO, Either[ImageFailure, Binding]] = replay =>
    Resource.eval:
      for
        _ <- seen.update(asked => asked.copy(bound = asked.bound :+ replay))
        _ <- starting
        ended <- IO.ref(Option.empty[JvmEnded])
        cancels <- IO.ref(Map.empty[AttemptId, Deferred[IO, Unit]])
      yield Right(Binding(jvm(ended, cancels), withoutData, FakeJvms.imageTime, FakeJvms.jvmStartTime))

  private def jvm(ended: Ref[IO, Option[JvmEnded]], cancels: Ref[IO, Map[AttemptId, Deferred[IO, Unit]]]): ReplayJvm =
    ReplayJvm(
      startHour = (attempt, _, _) =>
        for
          cancelled <- IO.deferred[Unit]
          _ <- cancels.update(_.updated(attempt, cancelled))
          _ <- seen.update(asked => asked.copy(started = asked.started :+ attempt))
        yield HourAttempt(
          progress = said.progress.map(Some(_)),
          moved = said.moved,
          outcome = ended.get.flatMap:
            case Some(JvmLost(cause)) => IO.pure(NotStarted(cause))
            case Some(already) => IO.pure(already)
            case None =>
              IO.race(cancelled.get, script(attempt))
                .map(_.fold(_ => Cancelled, identity))
                .flatTap:
                  case jvmEnded: JvmEnded => ended.set(Some(jvmEnded))
                  case _ => IO.unit
        ),
      cancel = attempt =>
        seen.update(asked => asked.copy(cancelled = asked.cancelled + attempt)) *>
          cancels.get.flatMap(_.get(attempt).traverse_(_.complete(()))),
      ended = ended.get,
      agentDropped = false
    )

object FakeJvms:

  /** @param bound the replays a JVM was started for, in order */
  final case class Seen(bound: Vector[UUID], started: Vector[AttemptId], cancelled: Set[AttemptId])

  /** What the JVMs say of every hour they hold.
    *
    * @param moved
    *   waits until they say something new
    */
  final case class Said(progress: IO[AttemptProgress], moved: IO[Unit])

  val allRead: Said = Said(IO.pure(AttemptProgress(runsDone = 1, runsTotal = Some(1))), moved = IO.never)

  /** A replay JVM that was lost before its `Ready`, as [[ReplayJvm.start]] hands it out. */
  def lostAtStart(cause: JvmLoss): Binding =
    val jvm = ReplayJvm(
      startHour = (_, _, _) => IO.pure(HourAttempt(IO.none, moved = IO.never, IO.pure(NotStarted(cause)))),
      cancel = _ => IO.unit,
      ended = IO.pure(Some(JvmLost(cause))),
      agentDropped = false
    )
    Binding(jvm, HourCoverage.Off, imageTime, jvmStartTime)

  val imageTime = 1200.millis
  val jvmStartTime = 300.millis

  val replayed: Done = Done(
    VerdictCounts(matched = 7, expectedMismatch = 0, mismatch = 0, couldNotReplay = 0, replayErrors = 0),
    groups = Nil,
    RuleHits.none,
    nonMatchRuns = Nil,
    coverage = None,
    HourTimings(waiting = 5.millis, replaying = 40.millis)
  )

  def create(
      script: AttemptId => IO[HourOutcome],
      withoutData: HourCoverage = HourCoverage.Off,
      said: Said = allRead,
      starting: IO[Unit] = IO.unit
  ): IO[FakeJvms] =
    IO.ref(Seen(Vector.empty, Vector.empty, Set.empty)).map(new FakeJvms(script, withoutData, said, starting, _))

  /** Every hour is replayed at once. */
  val replaying: IO[FakeJvms] = create(_ => IO.pure(replayed))

  /** No hour ends before it is cancelled. */
  val holding: IO[FakeJvms] = create(_ => IO.never)
