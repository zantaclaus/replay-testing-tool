package replay.tool.queue

import cats.effect.{IO, Resource}
import com.zaxxer.hikari.HikariConfig
import doobie.*
import doobie.hikari.HikariTransactor
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.AttemptId
import replay.tool.database.{Database, Lease}
import replay.tool.database.StoredWords.given
import replay.tool.settings.{DatabaseSettings, QueueSettings}
import replay.tool.vocabulary.ReplayStatus

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** One instance's sign of life: it keeps the instance in the registry and renews the leases of its hours.
  *
  * It has a connection of its own, so a pool that is busy or used up never costs an instance its hours.
  */
final class Heartbeat private (
    connection: Transactor[IO],
    instance: UUID,
    lease: FiniteDuration,
    hoursInFlight: Int
):

  /** Renews the lease of each of these attempts that still holds its hour in a replay that is still running, and writes
    * its progress. An attempt that is not among those returned has lost its lease or was stopped, and must be
    * cancelled.
    */
  def beat(held: List[HeldHour]): IO[Set[AttemptId]] =
    Heartbeat.renew(instance, lease, hoursInFlight, held).to[Set].transact(connection)

  private def remove: IO[Unit] =
    sql"DELETE FROM instance WHERE id = $instance".update.run.transact(connection).void

object Heartbeat:

  /** The instance is in the registry from its first beat until the resource is released. */
  def resource(
      database: DatabaseSettings,
      queue: QueueSettings,
      instance: UUID,
      hoursInFlight: Int
  ): Resource[IO, Heartbeat] =
    ownConnection(database, queue)
      .flatMap(connection =>
        Resource.make(IO.pure(Heartbeat(connection, instance, queue.lease, hoursInFlight)))(_.remove)
      )

  /** A beat that takes longer than the time to the next one is of no use, so connecting, the statement and the wait for
    * the server's answer all end by then.
    */
  private[queue] def ownConnection(database: DatabaseSettings, queue: QueueSettings): Resource[IO, Transactor[IO]] =
    val config = HikariConfig()
    config.setJdbcUrl(database.url)
    config.setUsername(database.user)
    config.setPassword(database.password.value)
    config.setMaximumPoolSize(1)
    config.setPoolName("replay-tool-heartbeat")
    config.setConnectionTimeout(queue.heartbeat.toMillis)
    config.addDataSourceProperty("options", Database.sessionOptions(database.copy(statementTimeout = queue.heartbeat)))
    config.addDataSourceProperty("socketTimeout", queue.heartbeat.toSeconds.max(1).toString)
    HikariTransactor.fromHikariConfig[IO](config)

  /** One statement. Only the attempts named are renewed: an hour this instance holds in the database and not in its
    * replay JVM (a claim whose answer was lost) is left to expire.
    *
    * An hour whose row is locked is still held and is passed over, because the lock is mostly the save of the hour
    * itself: waiting for it would hold up, and in the end fail, the renewal of every other hour. The reaper passes over
    * a locked row too, so the hour does not need the renewal.
    */
  private[queue] def renew(
      instance: UUID,
      lease: FiniteDuration,
      hoursInFlight: Int,
      held: List[HeldHour]
  ): Query0[AttemptId] =
    sql"""WITH alive AS (
            INSERT INTO instance (id, hours_in_flight, lease_until)
            VALUES ($instance, $hoursInFlight, ${Lease.until(lease)})
            ON CONFLICT (id) DO UPDATE SET lease_until = excluded.lease_until
          ), named AS (
            SELECT *
            FROM unnest(
                   ${held.map(_.attempt.replay).toArray}::uuid[],
                   ${held.map(_.attempt.hour.text).toArray}::text[],
                   ${held.map(_.attempt.number).toArray}::integer[],
                   ${held.map(_.runsDone).toArray}::bigint[],
                   ${held.map(_.runsTotal).toArray}::bigint[]
                 ) AS named (replay_id, hour, attempt, runs_done, runs_total)
          ), held AS (
            SELECT named.*
            FROM named
            JOIN replay_hour h ON h.replay_id = named.replay_id AND h.hour = named.hour AND h.attempt = named.attempt
            JOIN replay r ON r.id = named.replay_id
            WHERE h.holder = $instance AND h.status = ${HourStatus.Running.inStatement} AND r.status = ${ReplayStatus.Running}
          ), free AS (
            SELECT h.replay_id, h.hour
            FROM replay_hour h
            WHERE h.holder = $instance AND h.status = ${HourStatus.Running.inStatement}
              AND (h.replay_id, h.hour, h.attempt) IN (SELECT replay_id, hour, attempt FROM held)
            FOR NO KEY UPDATE SKIP LOCKED
          ), renewed AS (
            UPDATE replay_hour h
            SET lease_until = ${Lease.until(lease)}, runs_done = held.runs_done, runs_total = held.runs_total
            FROM held
            JOIN free ON free.replay_id = held.replay_id AND free.hour = held.hour
            WHERE h.replay_id = held.replay_id AND h.hour = held.hour
          )
          SELECT replay_id, hour, attempt FROM held""".query[AttemptId]
