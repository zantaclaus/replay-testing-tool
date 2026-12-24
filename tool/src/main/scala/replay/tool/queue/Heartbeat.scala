package replay.tool.queue

import cats.effect.{IO, Resource}
import com.zaxxer.hikari.HikariConfig
import doobie.*
import doobie.hikari.HikariTransactor
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.AttemptId
import replay.tool.database.Database
import replay.tool.database.StoredWords.given
import replay.tool.settings.{DatabaseSettings, QueueSettings}

import java.util.UUID

/** One instance's sign of life: it keeps the instance in the registry and renews the leases of its hours.
  *
  * It has a connection of its own, so a pool that is busy or used up never costs an instance its hours.
  */
final class Heartbeat private (connection: Transactor[IO], instance: UUID, hoursInFlight: Int):

  /** Renews the lease of each of these attempts that still holds its hour in a replay that is still running, and writes
    * its progress. An attempt that is not among those returned has lost its lease or was stopped, and must be
    * cancelled.
    */
  def beat(held: List[HeldHour]): IO[Set[AttemptId]] =
    Heartbeat.renew(instance, hoursInFlight, held).to[Set].transact(connection)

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
      .flatMap(connection => Resource.make(IO.pure(Heartbeat(connection, instance, hoursInFlight)))(_.remove))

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
    */
  private[queue] def renew(instance: UUID, hoursInFlight: Int, held: List[HeldHour]): Query0[AttemptId] =
    sql"""WITH alive AS (
            INSERT INTO instance (id, hours_in_flight) VALUES ($instance, $hoursInFlight)
            ON CONFLICT (id) DO UPDATE SET heartbeat_at = now()
          )
          UPDATE replay_hour h
          SET heartbeat_at = now(), runs_done = held.runs_done, runs_total = held.runs_total
          FROM unnest(
                 ${held.map(_.attempt.replay).toArray}::uuid[],
                 ${held.map(_.attempt.hour.text).toArray}::text[],
                 ${held.map(_.attempt.number).toArray}::integer[],
                 ${held.map(_.runsDone).toArray}::bigint[],
                 ${held.map(_.runsTotal).toArray}::bigint[]
               ) AS held (replay_id, hour, attempt, runs_done, runs_total)
          JOIN replay r ON r.id = held.replay_id
          WHERE h.holder = $instance AND h.status = ${HourStatus.Running.inStatement}
            AND h.replay_id = held.replay_id AND h.hour = held.hour AND h.attempt = held.attempt
            AND r.status = 'running'
          RETURNING h.replay_id, h.hour, h.attempt""".query[AttemptId]
