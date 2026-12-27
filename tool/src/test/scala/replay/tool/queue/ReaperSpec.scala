package replay.tool.queue

import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*

import java.util.UUID
import scala.concurrent.duration.DurationInt

class ReaperSpec extends QueueSuite:

  test("an hour whose lease expired returns to the queue, and its attempt ends as lease lost"):
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queueOf())
      _ <- expireLease(claimed.attempt)
      reaped <- reaper.reap
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(reaped, Reaped(requeued = 1, failed = 0))
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 1, failedAttempts = 1, solo = false))
      assertEquals(attempts.map(_.cause), List(Some("lease lost")))

  test("an hour whose lease is still good is left to its holder"):
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queueOf())
      reaped <- reaper.reap
      row <- hourRow(claimed.attempt)
    yield
      assertEquals(reaped, Reaped(requeued = 0, failed = 0))
      assertEquals(row.status, "running")

  test("a lease ends when its holder promised, whatever lease the instance that reaps has"):
    val patient = HourQueue(transactor, UUID.randomUUID, settings.copy(lease = 1.hour))
    val impatientReaper = Reaper(transactor, settings.copy(lease = 1.milli))
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(patient)
      reaped <- impatientReaper.reap
      row <- hourRow(claimed.attempt)
    yield
      assertEquals(reaped, Reaped(requeued = 0, failed = 0))
      assertEquals(row.status, "running")

  test("an hour whose lease expires on its last attempt ends as failed, attempts exhausted"):
    val oneAttempt = Reaper(transactor, settings.copy(hourAttempts = 1))
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queueOf())
      _ <- expireLease(claimed.attempt)
      reaped <- oneAttempt.reap
      row <- hourRow(claimed.attempt)
    yield
      assertEquals(reaped, Reaped(requeued = 0, failed = 1))
      assertEquals(
        row,
        HourRow("failed", Some("attempts exhausted"), holder = None, attempt = 1, failedAttempts = 1, solo = false)
      )

  test("another instance takes over an hour whose lease expired, as the next attempt"):
    val taker = UUID.randomUUID
    for
      _ <- replayOf("2026120800")
      lost <- claimBy(queueOf())
      beforeExpiry <- queueOf(taker).claim(Nil)
      _ <- expireLease(lost.attempt)
      _ <- reaper.reap
      taken <- queueOf(taker).claim(Nil)
      row <- hourRow(lost.attempt)
    yield
      assertEquals(beforeExpiry, None)
      assertEquals(taken, Some(ClaimedHour(lost.attempt.copy(number = 2), solo = false)))
      assertEquals(row.holder, Some(taker))

  test("an instance that stopped heartbeating leaves the registry, and a live one stays"):
    val (dead, live) = (UUID.randomUUID, UUID.randomUUID)
    val registered = sql"SELECT id FROM instance".query[UUID].to[Set].transact(transactor)
    for
      _ <- List(dead, live)
        .traverse_(id =>
          sql"INSERT INTO instance (id, hours_in_flight, lease_until) VALUES ($id, 2, now() + interval '30 seconds')".update.run
        )
        .transact(transactor)
      _ <- sql"UPDATE instance SET lease_until = now() - interval '1 second' WHERE id = $dead".update.run
        .transact(transactor)
      _ <- reaper.reap
      left <- registered
    yield assertEquals(left, Set(live))
