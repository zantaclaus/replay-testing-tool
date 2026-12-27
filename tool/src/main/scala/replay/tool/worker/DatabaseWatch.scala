package replay.tool.worker

import cats.effect.{IO, Ref}
import cats.syntax.all.*

import scala.concurrent.duration.FiniteDuration

/** Since when this instance has had the database without a failure.
  *
  * An instance may judge the leases of others only when that is a whole lease. After an outage every lease in the
  * database has run out, also those of holders that are alive and will renew at their next heartbeat; whoever reaped
  * first would take their hours.
  */
private[worker] final class DatabaseWatch private (since: Ref[IO, FiniteDuration], lease: FiniteDuration):

  /** Runs a step that asks the database something. */
  def over[A](step: IO[A]): IO[A] = step.onError(_ => IO.monotonic.flatMap(since.set))

  val mayJudgeLeases: IO[Boolean] = (IO.monotonic, since.get).mapN((now, since) => now - since >= lease)

private[worker] object DatabaseWatch:

  /** An instance that starts has seen nothing yet. */
  def create(lease: FiniteDuration): IO[DatabaseWatch] =
    IO.monotonic.flatMap(IO.ref).map(new DatabaseWatch(_, lease))
