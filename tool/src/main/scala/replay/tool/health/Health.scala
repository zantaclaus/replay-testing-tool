package replay.tool.health

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import doobie.{ConnectionIO, Transactor}
import replay.tool.health.DependencyState.{Down, Ok, Slow}
import replay.tool.queue.HourStatus
import replay.tool.settings.QueueSettings

import java.util.concurrent.TimeoutException
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** What `/readiness` and `/service/readiness` answer.
  *
  * A dependency is `ok` when its probe succeeds within `probeTimeout`, `slow` when the probe has not ended by then (the
  * dependency may well be up; nobody waits to find out), and `down` when the probe fails.
  *
  * @param registry
  *   succeeds when the image registry answers
  * @param bucket
  *   succeeds when the bucket of recorded runs answers
  */
final class Health(
    transactor: Transactor[IO],
    queue: QueueSettings,
    registry: IO[Unit],
    bucket: IO[Unit],
    probeTimeout: FiniteDuration = Health.ProbeTimeout
):

  /** Whether this instance can serve: its database answers in time. */
  def ready: IO[Boolean] = probe(queueState.transact(transactor)).map(_.isRight)

  /** Every dependency and the queue. The queue is counted by the database, so every instance answers the same; it reads
    * as empty when the database gave no answer.
    */
  def serviceReadiness: IO[ServiceReadiness] =
    (probe(queueState.transact(transactor)), probe(registry), probe(bucket), Memory.now).parMapN:
      (database, registry, bucket, memory) =>
        ServiceReadiness(
          database = state(database),
          registry = state(registry),
          bucket = state(bucket),
          queue = database.getOrElse(QueueState(workers = 0, busy = 0, waiting = 0)),
          memory = memory
        )

  // Forgetting a probe that is over its time, not waiting for it to stop, is what keeps the answer within the timeout.
  private def probe[A](look: IO[A]): IO[Either[DependencyState, A]] =
    look
      .timeoutAndForget(probeTimeout)
      .attempt
      .map(_.leftMap:
        case _: TimeoutException => Slow
        case _ => Down)

  private def state[A](probed: Either[DependencyState, A]): DependencyState = probed.fold(identity, _ => Ok)

  /** An instance is live, and an hour's lease is live, while its heartbeat is younger than the lease. */
  private def queueState: ConnectionIO[QueueState] =
    val leaseAgo = fr"now() - ${queue.lease.toMillis} * interval '1 millisecond'"
    sql"""SELECT (SELECT coalesce(sum(hours_in_flight), 0)::int FROM instance WHERE heartbeat_at > $leaseAgo),
                 (SELECT count(*)::int FROM replay_hour
                  WHERE status = ${HourStatus.Running} AND heartbeat_at > $leaseAgo),
                 (SELECT count(*)::int FROM replay_hour WHERE status = ${HourStatus.Queued})"""
      .query[QueueState]
      .unique

object Health:

  private val ProbeTimeout: FiniteDuration = 2.seconds
