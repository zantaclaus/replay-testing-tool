package replay.tool.health

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import doobie.{ConnectionIO, Transactor}
import replay.tool.settings.QueueSettings

import java.util.UUID

/** The instance registry: one row of `instance` per running tool process, kept live by a heartbeat. The queue's
  * `workers` is counted from it.
  */
object Instances:

  /** Registers this instance for as long as the resource is held.
    *
    * @param hoursInFlight
    *   the hours this instance can keep in flight
    */
  def registered(
      transactor: Transactor[IO],
      instance: UUID,
      hoursInFlight: Int,
      queue: QueueSettings
  ): Resource[IO, Unit] =
    val renew = heartbeat(instance, hoursInFlight).transact(transactor)
    val register = (removeGone(queue) *> heartbeat(instance, hoursInFlight)).transact(transactor)
    // A heartbeat that fails is made up for by the next: the lease outlasts two missed heartbeats.
    val renewing = (IO.sleep(queue.heartbeat) *> renew.attempt).foreverM
    Resource.make(register)(_ => remove(instance).transact(transactor).void) *> renewing.background.void

  // Also an insert, so an instance that was taken for gone while it could not reach the database is back at once.
  private def heartbeat(instance: UUID, hoursInFlight: Int): ConnectionIO[Int] =
    sql"""INSERT INTO instance (id, hours_in_flight) VALUES ($instance, $hoursInFlight)
          ON CONFLICT (id) DO UPDATE SET heartbeat_at = now(), hours_in_flight = EXCLUDED.hours_in_flight""".update.run

  private def remove(instance: UUID): ConnectionIO[Int] =
    sql"DELETE FROM instance WHERE id = $instance".update.run

  /** An instance that was killed leaves its row behind; the next one to start clears it away. */
  private def removeGone(queue: QueueSettings): ConnectionIO[Int] =
    sql"""DELETE FROM instance
          WHERE heartbeat_at < now() - ${queue.lease.toMillis} * interval '1 millisecond'""".update.run
