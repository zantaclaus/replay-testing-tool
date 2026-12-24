package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Hour
import replay.protocol.AttemptId
import replay.tool.database.PostgresSuite
import replay.tool.database.StoredWords.given
import replay.tool.settings.QueueSettings

import java.util.UUID
import scala.concurrent.duration.DurationInt

/** A Postgres whose queue is empty before every test, and the few words the queue's tests are written in. */
trait QueueSuite extends PostgresSuite:

  val settings: QueueSettings =
    QueueSettings(hourAttempts = 3, lease = 30.seconds, heartbeat = 10.seconds, poll = 2.seconds)

  /** What a suite does to the schema before its tests use it. */
  protected def schemaChange: ConnectionIO[Unit] = ().pure[ConnectionIO]

  override def beforeEach(context: BeforeEach): Unit =
    (schemaChange *> sql"TRUNCATE replay, instance CASCADE".update.run).transact(transactor).void.unsafeRunSync()

  def hour(text: String): Hour = Hour.parse(text).get

  def queueOf(instance: UUID = UUID.randomUUID, hourAttempts: Int = settings.hourAttempts): HourQueue =
    HourQueue(transactor, instance, settings.copy(hourAttempts = hourAttempts))

  def reaper: Reaper = Reaper(transactor, settings)

  /** A queued replay with these hours, requested after every replay made before it. */
  def replayOf(hours: String*): IO[UUID] = IO(UUID.randomUUID).flatMap: id =>
    val replay =
      sql"""INSERT INTO replay
              (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage, requested_at)
            VALUES
              ($id, 'allocate-order', 'commit', 'sha256:digest', ${hours.min}, ${hours.max}, 4, true,
               clock_timestamp())"""
    val itsHours =
      hours.toList.traverse_(hour => sql"INSERT INTO replay_hour (replay_id, hour) VALUES ($id, $hour)".update.run)
    (replay.update.run *> itsHours).transact(transactor).as(id)

  /** The hour an instance that holds nothing gets. */
  def claimBy(queue: HourQueue): IO[ClaimedHour] =
    queue.claim(Nil).map(_.getOrElse(fail("there was no hour to claim")))

  /** What Stop does to the queue: the replay and its hours that have not ended become `stopped`. */
  def stop(replay: UUID): IO[Unit] =
    (sql"UPDATE replay SET status = 'stopped' WHERE id = $replay".update.run *>
      sql"UPDATE replay_hour SET status = 'stopped' WHERE replay_id = $replay AND status IN ('queued', 'running')".update.run)
      .transact(transactor)
      .void

  /** Moves the hour's last heartbeat into the past on the database's clock, further than any lease. */
  def expireLease(attempt: AttemptId): IO[Unit] =
    sql"""UPDATE replay_hour SET heartbeat_at = now() - interval '1 hour'
          WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}""".update.run.transact(transactor).void

  def hourRow(replay: UUID, hour: Hour): IO[HourRow] =
    sql"""SELECT status, failure, holder, attempt, failed_attempts, solo
          FROM replay_hour WHERE replay_id = $replay AND hour = $hour""".query[HourRow].unique.transact(transactor)

  def hourRow(attempt: AttemptId): IO[HourRow] = hourRow(attempt.replay, attempt.hour)

  /** The attempts at the hour, first to latest. */
  def attemptRows(replay: UUID, hour: Hour): IO[List[AttemptRow]] =
    sql"""SELECT number, instance, cause, failure
          FROM hour_attempt WHERE replay_id = $replay AND hour = $hour ORDER BY number"""
      .query[AttemptRow]
      .to[List]
      .transact(transactor)

  def attemptRows(attempt: AttemptId): IO[List[AttemptRow]] = attemptRows(attempt.replay, attempt.hour)
