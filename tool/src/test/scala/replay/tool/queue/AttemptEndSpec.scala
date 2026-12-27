package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.{HourFailure, HourTimings, StartFailure}
import replay.tool.database.StoredWords.given
import replay.tool.settings.QueueSettings

import java.util.UUID
import scala.concurrent.duration.DurationInt

class AttemptEndSpec extends QueueSuite:

  private val noSteps = AttemptSteps.none

  test("a released attempt gives the hour back to the queue and uses up no attempt"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      held <- queue.release(claimed.attempt, noSteps)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assert(held)
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 1, failedAttempts = 0, solo = false))
      assertEquals(attempts.map(_.cause), List(Some("released")))

  test("a failure that may be retried gives the hour back to the queue and uses up an attempt"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.fail(claimed.attempt, HourFailure.BucketUnreachable, noSteps)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 1, failedAttempts = 1, solo = false))
      assertEquals(attempts.map(a => (a.cause, a.failure)), List((Some("hour failed"), Some("bucket unreachable"))))

  test("an hour whose last attempt fails ends as failed, attempts exhausted"):
    val queue = queueOf(hourAttempts = 2)
    for
      _ <- replayOf("2026120800")
      first <- claimBy(queue)
      _ <- queue.fail(first.attempt, HourFailure.BucketUnreachable, noSteps)
      second <- claimBy(queue)
      _ <- queue.fail(second.attempt, HourFailure.LanesExhausted, noSteps)
      row <- hourRow(second.attempt)
      attempts <- attemptRows(second.attempt)
      next <- queue.claim(Nil)
    yield
      assertEquals(
        row,
        HourRow("failed", Some("attempts exhausted"), holder = None, attempt = 2, failedAttempts = 2, solo = false)
      )
      assertEquals(attempts.map(_.failure), List(Some("bucket unreachable"), Some("lanes exhausted")))
      assertEquals(next, None)

  test("a failure that cannot be retried fails the hour at once, with the engine's word"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.fail(claimed.attempt, HourFailure.NoExport, noSteps)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(
        row,
        HourRow("failed", Some("no export"), holder = None, attempt = 1, failedAttempts = 1, solo = false)
      )
      assertEquals(attempts.map(a => (a.cause, a.failure)), List((Some("hour failed"), Some("no export"))))

  test("a replay JVM that speaks another protocol version fails the hour at once"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.protocolMismatch(claimed.attempt, noSteps)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals((row.status, row.failure), ("failed", Some("protocol mismatch")))
      assertEquals(attempts.map(a => (a.cause, a.failure)), List((Some("hour failed"), Some("protocol mismatch"))))

  test("a lost replay JVM uses up an attempt and makes the hour solo"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.jvmLost(claimed.attempt, noSteps)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 1, failedAttempts = 1, solo = true))
      assertEquals(attempts.map(_.cause), List(Some("jvm lost")))

  test("an hour given back after its last allowed claim fails, though none of its attempts counted"):
    val queue = queueOf()
    val claimAndRelease = claimBy(queue).flatMap(claimed => queue.release(claimed.attempt, noSteps).as(claimed.attempt))
    for
      _ <- replayOf("2026120800")
      beforeTheCap <- claimAndRelease.replicateA(QueueSettings.MaxClaims - 1).map(_.last).flatMap(hourRow)
      atTheCap <- claimAndRelease.flatMap(hourRow)
    yield
      assertEquals(beforeTheCap.status, "queued")
      assertEquals(
        atTheCap,
        HourRow(
          "failed",
          Some("attempts exhausted"),
          None,
          attempt = QueueSettings.MaxClaims,
          failedAttempts = 0,
          solo = false
        )
      )

  test("a start failure fails every hour of the replay that has not ended, whoever holds it"):
    val queue = queueOf()
    val other = queueOf()
    for
      replay <- replayOf("2026120800", "2026120801", "2026120802")
      mine <- claimBy(queue)
      theirs <- claimBy(other)
      _ <- queue.startFailed(replay, StartFailure.AdapterNotLoaded)
      rows <- List("2026120800", "2026120801", "2026120802").traverse(text => hourRow(replay, hour(text)))
      attempts <- List(mine, theirs).flatTraverse(claimed => attemptRows(claimed.attempt))
      theirsStillHeld <- other.jvmLost(theirs.attempt, noSteps)
    yield
      assertEquals(
        rows.map(row => (row.status, row.failure, row.holder)),
        List.fill(3)(("failed", Some("adapter not loaded"), None))
      )
      assertEquals(
        attempts.map(a => (a.cause, a.failure)),
        List.fill(2)((Some("hour failed"), Some("adapter not loaded")))
      )
      assert(!theirsStillHeld)

  test("an hour claimed while a start failure is being written fails too, and its attempt ends"):
    val queue = queueOf()
    val theHour = hour("2026120800")
    // The claim commits only once another statement waits for a lock: the start failure, at the row the claim holds.
    val untilAnotherStatementWaits =
      sql"""DO 'BEGIN
                  WHILE NOT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted) LOOP PERFORM pg_sleep(0.01); END LOOP;
                END'""".update.run
    def claimHeldOpen(replay: UUID) =
      (Claim.from(replay, UUID.randomUUID, mayBeSolo = true) <* untilAnotherStatementWaits).transact(transactor)
    // Asked of the replay's row, which a claim waits for: asked of the hour's row, the claim would skip the hour.
    def untilTheClaimHoldsTheReplay(replay: UUID): IO[Unit] =
      sql"SELECT 1 FROM replay WHERE id = $replay FOR UPDATE SKIP LOCKED"
        .query[Int]
        .option
        .transact(transactor)
        .flatMap(free => (IO.sleep(10.millis) *> untilTheClaimHoldsTheReplay(replay)).whenA(free.isDefined))
    for
      replay <- replayOf(theHour.text)
      _ <- claimHeldOpen(replay).background.surround:
        untilTheClaimHoldsTheReplay(replay) *> queue.startFailed(replay, StartFailure.AdapterNotLoaded)
      row <- hourRow(replay, theHour)
      attempts <- attemptRows(replay, theHour)
    yield
      assertEquals((row.status, row.failure), ("failed", Some("adapter not loaded")))
      assertEquals(
        attempts.map(a => (a.cause, a.failure)),
        List((Some("hour failed"), Some("adapter not loaded")))
      )

  test("a start failure ends an hour no earlier than it was claimed, also when it began before the claim"):
    val queue = queueOf()
    def claimedAfterTheFailureBegins(replay: UUID) =
      sql"UPDATE replay_hour SET claimed_at = now() + interval '1 second' WHERE replay_id = $replay".update.run *>
        sql"UPDATE hour_attempt SET claimed_at = now() + interval '1 second' WHERE replay_id = $replay".update.run
    val endedInOrder =
      for
        replay <- replayOf("2026120800")
        _ <- claimBy(queue)
        _ <- claimedAfterTheFailureBegins(replay).transact(transactor)
        _ <- queue.startFailed(replay, StartFailure.AdapterNotLoaded)
        inOrder <- sql"""SELECT h.finished_at >= h.claimed_at AND a.ended_at >= a.claimed_at
                         FROM replay_hour h JOIN hour_attempt a USING (replay_id, hour)
                         WHERE h.replay_id = $replay""".query[Boolean].unique.transact(transactor)
      yield inOrder

    assertIO(endedInOrder, true)

  test("a start failure leaves the hours of other replays alone"):
    val queue = queueOf()
    for
      failing <- replayOf("2026120800")
      other <- replayOf("2026120900")
      _ <- queue.startFailed(failing, StartFailure.AdapterApiUnsupported)
      row <- hourRow(other, hour("2026120900"))
    yield assertEquals(row.status, "queued")

  test("an image that may be had later gives the hour back to the queue and uses up an attempt"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.imageUnavailable(claimed.attempt, retryable = true, noSteps)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals((row.status, row.failure, row.failedAttempts), ("queued", None, 1))
      assertEquals(attempts.map(a => (a.cause, a.failure)), List((Some("hour failed"), Some("image unavailable"))))

  test("an image that will never be had fails every hour of the replay that has not ended"):
    val queue = queueOf()
    for
      replay <- replayOf("2026120800", "2026120801")
      claimed <- claimBy(queue)
      _ <- queue.imageUnavailable(claimed.attempt, retryable = false, noSteps)
      rows <- List("2026120800", "2026120801").traverse(text => hourRow(replay, hour(text)))
    yield assertEquals(rows.map(row => (row.status, row.failure)), List.fill(2)(("failed", Some("image unavailable"))))

  test("a stop ends the attempt of a running hour as stopped, and its holder can end the hour no more"):
    val queue = queueOf()
    for
      replay <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- stop(replay)
      stillHeld <- queue.release(claimed.attempt, noSteps)
      attempts <- attemptRows(claimed.attempt)
      row <- hourRow(claimed.attempt)
    yield
      assert(!stillHeld)
      assertEquals(attempts.map(_.cause), List(Some("stopped")))
      assertEquals(row.status, "stopped")

  test("an attempt that lost its lease can no longer end the hour"):
    val late = queueOf()
    val taker = queueOf()
    for
      _ <- replayOf("2026120800")
      lost <- claimBy(late)
      _ <- expireLease(lost.attempt)
      _ <- reaper.reap
      taken <- claimBy(taker)
      afterTakeover <- hourRow(taken.attempt)
      written <- List(
        late.release(lost.attempt, noSteps),
        late.fail(lost.attempt, HourFailure.NoExport, noSteps),
        late.protocolMismatch(lost.attempt, noSteps),
        late.jvmLost(lost.attempt, noSteps)
      ).sequence
      row <- hourRow(taken.attempt)
      attempts <- attemptRows(taken.attempt)
    yield
      assertEquals(written, List(false, false, false, false))
      assertEquals(row, afterTakeover)
      assertEquals(attempts.map(_.cause), List(Some("lease lost"), None))

  test("the steps an attempt timed are stored with it"):
    val queue = queueOf()
    val steps = AttemptSteps(Some(1200.millis), Some(9.seconds), Some(HourTimings(300.millis, 40.seconds)))
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.release(claimed.attempt, steps)
      stored <- sql"""SELECT image_millis, jvm_start_millis, wait_millis, replay_millis, save_millis
                      FROM hour_attempt
                      WHERE replay_id = ${claimed.attempt.replay} AND hour = ${claimed.attempt.hour}"""
        .query[(Option[Long], Option[Long], Option[Long], Option[Long], Option[Long])]
        .unique
        .transact(transactor)
    yield assertEquals(stored, (Some(1200L), Some(9000L), Some(300L), Some(40000L), None))
