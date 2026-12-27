package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Hour
import replay.protocol.AttemptId
import replay.tool.TestSettings
import replay.tool.database.StoredWords.given
import replay.tool.database.{EmptyDatabase, ReplayRows}
import replay.tool.replays.{ImageProblem, Replays}
import replay.tool.settings.QueueSettings

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** A Postgres whose queue is empty before every test, and the few words the queue's tests are written in. */
trait QueueSuite extends EmptyDatabase:

  export replay.domain.Fixtures.hour

  val settings: QueueSettings = TestSettings.queue

  def queueOf(
      instance: UUID = UUID.randomUUID,
      hourAttempts: Int = settings.hourAttempts,
      retryPause: FiniteDuration = settings.retryPause,
      outageLimit: FiniteDuration = settings.outageLimit
  ): HourQueue =
    val changed = settings.copy(hourAttempts = hourAttempts, retryPause = retryPause, outageLimit = outageLimit)
    HourQueue(transactor, instance, changed)

  def reaper: Reaper = Reaper(transactor, settings)

  /** A queued replay with these hours, requested after every replay made before it. */
  def replayOf(hours: String*): IO[UUID] =
    val rows =
      for
        id <- ReplayRows.insertReplay(from = hours.min, to = hours.max)
        _ <- hours.toList.traverse_ : hour =>
          sql"INSERT INTO replay_hour (replay_id, hour) VALUES ($id, $hour)".update.run
      yield id
    rows.transact(transactor)

  /** The hour an instance that holds nothing gets. */
  def claimBy(queue: HourQueue): IO[ClaimedHour] =
    queue.claim(Nil).map(_.getOrElse(fail("there was no hour to claim")))

  /** Stop, as the API does it. */
  def stop(replay: UUID): IO[Unit] =
    Replays(transactor, _ => IO.pure(Left(ImageProblem.UnknownImage)), lanes = 4, supportedAdapterApi = 1)
      .stop(replay)
      .map(stopped => assertEquals(stopped, Right(())))

  /** Ends the hour's lease on the database's clock, as when its holder stopped renewing. */
  def expireLease(attempt: AttemptId): IO[Unit] =
    sql"""UPDATE replay_hour SET lease_until = now() - interval '1 second'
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
