package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import fs2.Stream
import replay.protocol.{AttemptId, HourFailure}
import replay.tool.database.StoredWords.given

import java.util.UUID
import scala.concurrent.duration.DurationInt

class ClaimSpec extends QueueSuite:

  test("an instance that holds nothing claims the first hour of the oldest replay"):
    for
      older <- replayOf("2026120801", "2026120800")
      _ <- replayOf("2026120700")
      claimed <- queueOf().claim(Nil)
    yield assertEquals(claimed, Some(ClaimedHour(AttemptId(older, hour("2026120800"), number = 1), solo = false)))

  test("hours are claimed oldest replay first and in hour order, until none is left"):
    for
      older <- replayOf("2026120801", "2026120800")
      newer <- replayOf("2026120700")
      queue = queueOf()
      claims <- queue.claim(Nil).replicateA(4)
    yield assertEquals(
      claims.map(_.map(claimed => (claimed.attempt.replay, claimed.attempt.hour.text))),
      List(Some((older, "2026120800")), Some((older, "2026120801")), Some((newer, "2026120700")), None)
    )

  test("a claim makes the instance the holder of the hour and opens its first attempt"):
    val instance = UUID.randomUUID
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queueOf(instance))
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(row, HourRow("running", None, Some(instance), attempt = 1, failedAttempts = 0, solo = false))
      assertEquals(attempts, List(AttemptRow(1, instance, cause = None, failure = None)))

  test("a claim gives the hour a lease that starts now on the database's clock"):
    for
      replay <- replayOf("2026120800")
      _ <- claimBy(queueOf())
      leaseAge <-
        sql"SELECT extract(epoch FROM now() - heartbeat_at)::float8 FROM replay_hour WHERE replay_id = $replay"
          .query[Double]
          .unique
          .transact(transactor)
    yield assert(leaseAge >= 0 && leaseAge < settings.lease.toSeconds, leaseAge)

  test("an attempt records how long its hour waited in the queue"):
    for
      replay <- replayOf("2026120800")
      _ <- sql"UPDATE replay SET requested_at = now() - interval '90 seconds' WHERE id = $replay".update.run
        .transact(transactor)
      _ <- claimBy(queueOf())
      claimMillis <- sql"SELECT claim_millis FROM hour_attempt WHERE replay_id = $replay"
        .query[Long]
        .unique
        .transact(transactor)
    yield assert(claimMillis >= 90_000 && claimMillis < 120_000, claimMillis)

  test("the first claim of a replay's hours sets the replay running"):
    def statusAndStart(replay: UUID) =
      sql"SELECT status, started_at IS NOT NULL FROM replay WHERE id = $replay"
        .query[(String, Boolean)]
        .unique
        .transact(transactor)
    for
      replay <- replayOf("2026120800")
      before <- statusAndStart(replay)
      _ <- claimBy(queueOf())
      after <- statusAndStart(replay)
    yield
      assertEquals(before, ("queued", false))
      assertEquals(after, ("running", true))

  test("an instance that holds hours claims the next hour of their replay"):
    val queue = queueOf()
    for
      replay <- replayOf("2026120800", "2026120801")
      first <- claimBy(queue)
      second <- queue.claim(List(first))
    yield assertEquals(second.map(_.attempt), Some(AttemptId(replay, hour("2026120801"), number = 1)))

  test("an instance that holds hours claims nothing from another replay"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      _ <- replayOf("2026120900")
      held <- claimBy(queue)
      more <- queue.claim(List(held))
    yield assertEquals(more, None)

  test("an instance bound to a newer replay stops claiming when an hour of an older replay is queued again"):
    val bound = queueOf()
    val other = queueOf()
    for
      older <- replayOf("2026120800")
      _ <- replayOf("2026120900", "2026120901", "2026120902")
      taken <- claimBy(other)
      first <- claimBy(bound)
      second <- bound.claim(List(first))
      _ <- other.release(taken.attempt, AttemptSteps.none)
      whileBound <- bound.claim(List(first) ++ second)
      onceFree <- bound.claim(Nil)
    yield
      assert(second.nonEmpty, "the newer replay's hours were claimed while the older replay had none queued")
      assertEquals(whileBound, None)
      assertEquals(onceFree.map(_.attempt), Some(AttemptId(older, hour("2026120800"), number = 2)))

  test("two instances that claim at the same time never get the same hour"):
    val hours = hour("2026120100").to(hour("2026120123")).map(_.text)
    def claimEverything(queue: HourQueue): IO[List[ClaimedHour]] =
      Stream.repeatEval(queue.claim(Nil)).unNoneTerminate.compile.toList
    val oneRace =
      for
        replay <- replayOf(hours*)
        instances = List(queueOf(), queueOf())
        claimed <- (instances ++ instances).parFlatTraverse(claimEverything)
        attempts <- sql"SELECT count(*)::int FROM hour_attempt WHERE replay_id = $replay"
          .query[Int]
          .unique
          .transact(transactor)
      yield
        assertEquals(claimed.map(_.attempt.hour.text).sorted, hours)
        assertEquals(attempts, hours.size)
    oneRace.replicateA_(20)

  test("an hour whose attempt lost its replay JVM is claimed again as a solo hour"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      first <- claimBy(queue)
      _ <- queue.jvmLost(first.attempt, AttemptSteps.none)
      again <- claimBy(queue)
    yield assertEquals(again, ClaimedHour(first.attempt.copy(number = 2), solo = true))

  test("an instance that holds other hours passes over a solo hour"):
    val holding = queueOf()
    val other = queueOf()
    for
      replay <- replayOf("2026120800", "2026120801", "2026120802")
      held <- claimBy(holding)
      poison <- claimBy(other)
      _ <- other.jvmLost(poison.attempt, AttemptSteps.none)
      next <- holding.claim(List(held))
    yield assertEquals(next, Some(ClaimedHour(AttemptId(replay, hour("2026120802"), number = 1), solo = false)))

  test("an instance that holds a solo hour claims nothing else"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800", "2026120801")
      first <- claimBy(queue)
      _ <- queue.jvmLost(first.attempt, AttemptSteps.none)
      solo <- claimBy(queue)
      more <- queue.claim(List(solo))
    yield assertEquals(more, None)

  test("no hour of a stopped replay is claimed, by an instance that holds nothing or by one that holds its hours"):
    val queue = queueOf()
    for
      replay <- replayOf("2026120800", "2026120801")
      held <- claimBy(queue)
      _ <- stop(replay)
      byIdle <- queueOf().claim(Nil)
      byHolder <- queue.claim(List(held))
    yield assertEquals((byIdle, byHolder), (None, None))

  test("an hour that failed in a way that may pass is not claimed again before its pause has ended"):
    val queue = queueOf(retryPause = 1.hour)
    for
      _ <- replayOf("2026120800")
      failed <- claimBy(queue)
      _ <- queue.fail(failed.attempt, HourFailure.BucketUnreachable, AttemptSteps.none)
      duringThePause <- queue.claim(Nil)
      _ <- pauseEnds(failed.attempt)
      afterThePause <- queue.claim(Nil)
    yield
      assertEquals(duringThePause, None)
      assertEquals(afterThePause.map(_.attempt), Some(failed.attempt.copy(number = 2)))

  test("the pause grows with every failed attempt at the hour"):
    val queue = queueOf(retryPause = 10.minutes)
    def failOnce: IO[AttemptId] =
      claimBy(queue).flatMap(claimed =>
        queue.fail(claimed.attempt, HourFailure.BucketUnreachable, AttemptSteps.none).as(claimed.attempt)
      )
    for
      _ <- replayOf("2026120800")
      first <- failOnce
      afterOne <- minutesPaused(first)
      _ <- pauseEnds(first)
      _ <- failOnce
      afterTwo <- minutesPaused(first)
    yield assertEquals((afterOne, afterTwo), (10, 20))

  test("an idle instance passes over a replay whose only queued hours are pausing, and takes the next replay"):
    val queue = queueOf(retryPause = 1.hour)
    for
      _ <- replayOf("2026120800")
      newer <- replayOf("2026120900")
      failed <- claimBy(queue)
      _ <- queue.jvmLost(failed.attempt, AttemptSteps.none)
      next <- queue.claim(Nil)
    yield assertEquals(next.map(_.attempt.replay), Some(newer))

  test("an hour given back at shutdown or taken from a dead holder is claimed again at once, whatever the pause"):
    val queue = queueOf(retryPause = 1.hour)
    for
      _ <- replayOf("2026120800", "2026120801")
      released <- claimBy(queue)
      lost <- claimBy(queue)
      _ <- queue.release(released.attempt, AttemptSteps.none)
      _ <- expireLease(lost.attempt) *> reaper.reap
      again <- queue.claim(Nil).replicateA(2)
    yield assertEquals(again.flatten.map(_.attempt.hour), List(released.attempt.hour, lost.attempt.hour))

  test("an hour that could not be started is given back without using up an attempt, and pauses"):
    val queue = queueOf(retryPause = 1.hour)
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.notStarted(claimed.attempt, AttemptSteps.none)
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
      atOnce <- queue.claim(Nil)
    yield
      assertEquals((row.status, row.failedAttempts), ("queued", 0))
      assertEquals(attempts.map(_.cause), List(Some("released")))
      assertEquals(atOnce, None)

  private def pauseEnds(attempt: AttemptId): IO[Unit] =
    sql"UPDATE replay_hour SET not_before = now() WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}".update.run
      .transact(transactor)
      .void

  private def minutesPaused(attempt: AttemptId): IO[Int] =
    sql"""SELECT round(extract(epoch FROM not_before - now()) / 60)::int FROM replay_hour
          WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}""".query[Int].unique.transact(transactor)
