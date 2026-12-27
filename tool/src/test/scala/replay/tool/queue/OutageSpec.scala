package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.{AttemptId, HourFailure}
import replay.tool.database.StoredWords.given
import replay.tool.queue.HourFailureCause.{ImageUnavailable, Jvm, JvmNotStarted}
import replay.tool.supervisor.JvmLoss

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** Attempts that got nothing replayed for no fault of their hour. */
class OutageSpec extends QueueSuite:

  private val noSteps = AttemptSteps.none
  private val limit = 1.hour

  private def queue: HourQueue = queueOf(outageLimit = limit)

  private def notReplayed(queue: HourQueue, why: HourFailureCause = ImageUnavailable): IO[AttemptId] =
    claimBy(queue).flatMap(claimed => queue.notReplayed(claimed.attempt, why, noSteps).as(claimed.attempt))

  /** Moves what has ended in the replay so far into the past. */
  private def passes(replay: UUID, time: FiniteDuration): IO[Unit] =
    sql"""UPDATE hour_attempt SET ended_at = ended_at - ${time.toSeconds} * interval '1 second'
          WHERE replay_id = $replay""".update.run.transact(transactor).void

  private def statusAndFailure(replay: UUID, hours: String*): IO[List[(String, Option[String])]] =
    hours.toList.traverse(text => hourRow(replay, hour(text))).map(_.map(row => (row.status, row.failure)))

  test("a bucket that does not answer uses up no attempt of the hour, however often it is tried"):
    val impatient = queueOf(hourAttempts = 2)
    val bucketUnreachable = claimBy(impatient).flatMap: claimed =>
      impatient.fail(claimed.attempt, HourFailure.BucketUnreachable, noSteps)
    for
      replay <- replayOf("2026120800")
      _ <- bucketUnreachable.replicateA_(12)
      row <- hourRow(replay, hour("2026120800"))
      attempts <- attemptRows(replay, hour("2026120800"))
    yield
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 12, failedAttempts = 0, solo = false))
      assertEquals(
        attempts.map(attempt => (attempt.cause, attempt.failure)).distinct,
        List((Some("not replayed"), Some("bucket unreachable")))
      )

  test("an attempt that got no replay JVM says how the JVM was lost"):
    for
      _ <- replayOf("2026120800")
      attempt <- notReplayed(queue, Jvm(JvmLoss.Exited(1)))
      attempts <- attemptRows(attempt)
    yield assertEquals(attempts.map(a => (a.cause, a.failure)), List((Some("not replayed"), Some("exited 1"))))

  test("an outage shorter than the limit fails no hour"):
    for
      replay <- replayOf("2026120800", "2026120801")
      _ <- notReplayed(queue)
      _ <- passes(replay, limit - 1.minute)
      _ <- notReplayed(queue)
      hours <- statusAndFailure(replay, "2026120800", "2026120801")
    yield assertEquals(hours, List.fill(2)(("queued", None)))

  test("when nothing of a replay could be replayed for longer than the limit, its hours fail with what kept them"):
    for
      replay <- replayOf("2026120800", "2026120801")
      _ <- notReplayed(queue)
      _ <- passes(replay, limit + 1.minute)
      _ <- notReplayed(queue)
      hours <- statusAndFailure(replay, "2026120800", "2026120801")
    yield assertEquals(hours, List.fill(2)(("failed", Some("image unavailable"))))

  test("hours that no replay JVM came up for fail as that, not with how the last JVM was lost"):
    for
      replay <- replayOf("2026120800")
      _ <- notReplayed(queue, JvmNotStarted)
      _ <- passes(replay, limit + 1.minute)
      _ <- notReplayed(queue, Jvm(JvmLoss.NotReady))
      hours <- statusAndFailure(replay, "2026120800")
    yield assertEquals(hours, List(("failed", Some("replay JVM not started"))))

  test("an attempt that was replayed in between ends one outage, and the next begins anew"):
    val worker = queue
    for
      replay <- replayOf("2026120800", "2026120801")
      _ <- notReplayed(worker)
      _ <- passes(replay, limit)
      replayed <- claimBy(worker)
      _ <- worker.fail(replayed.attempt, HourFailure.NoExport, noSteps)
      _ <- passes(replay, 1.minute)
      _ <- notReplayed(worker)
      hours <- statusAndFailure(replay, "2026120801")
    yield assertEquals(hours, List(("queued", None)))

  test("an instance that shut down in between does not make an outage begin anew"):
    val worker = queue
    for
      replay <- replayOf("2026120800")
      _ <- notReplayed(worker)
      _ <- passes(replay, limit)
      released <- claimBy(worker)
      _ <- worker.release(released.attempt, noSteps)
      _ <- passes(replay, 1.minute)
      _ <- notReplayed(worker)
      hours <- statusAndFailure(replay, "2026120800")
    yield assertEquals(hours, List(("failed", Some("image unavailable"))))

  test("an instance that cannot replay fails no hour while another one is replaying"):
    val sick = queue
    for
      replay <- replayOf("2026120800", "2026120801")
      _ <- notReplayed(sick)
      _ <- passes(replay, limit + 1.minute)
      healthy <- claimBy(queueOf())
      _ <-
        sql"UPDATE replay_hour SET runs_total = 50000 WHERE replay_id = $replay AND hour = ${healthy.attempt.hour}".update.run
          .transact(transactor)
      _ <- notReplayed(sick)
      hours <- statusAndFailure(replay, "2026120800", "2026120801")
    yield assertEquals(hours, List(("running", None), ("queued", None)))
