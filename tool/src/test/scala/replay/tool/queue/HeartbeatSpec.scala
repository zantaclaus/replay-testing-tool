package replay.tool.queue

import cats.effect.{IO, Resource}
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.AttemptId
import replay.tool.database.StoredWords.given

import java.util.UUID

class HeartbeatSpec extends QueueSuite:

  private def heartbeatOf(instance: UUID): Resource[IO, Heartbeat] =
    Heartbeat.resource(database, settings, instance, hoursInFlight = 2)

  private def noProgress(claimed: ClaimedHour): HeldHour = HeldHour(claimed.attempt, runsDone = 0, runsTotal = None)

  private def leaseAge(attempt: AttemptId): IO[Double] =
    sql"""SELECT extract(epoch FROM now() - heartbeat_at)::float8
          FROM replay_hour WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}"""
      .query[Double]
      .unique
      .transact(transactor)

  private def registry: IO[List[(UUID, Int)]] =
    sql"SELECT id, hours_in_flight FROM instance".query[(UUID, Int)].to[List].transact(transactor)

  test("a heartbeat renews the lease of an hour the instance holds and writes its progress"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- replayOf("2026120800")
        claimed <- claimBy(queueOf(instance))
        _ <- expireLease(claimed.attempt)
        renewed <- heartbeat.beat(List(HeldHour(claimed.attempt, runsDone = 1200, runsTotal = Some(50000))))
        age <- leaseAge(claimed.attempt)
        progress <- sql"SELECT runs_done, runs_total FROM replay_hour WHERE replay_id = ${claimed.attempt.replay}"
          .query[(Long, Option[Long])]
          .unique
          .transact(transactor)
      yield
        assertEquals(renewed, Set(claimed.attempt))
        assert(age < settings.lease.toSeconds, age)
        assertEquals(progress, (1200L, Some(50000L)))

  test("a heartbeat does not renew an hour that another instance took over"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- replayOf("2026120800", "2026120801")
        kept <- claimBy(queueOf(instance))
        lost <- claimBy(queueOf(instance))
        _ <- expireLease(lost.attempt)
        _ <- reaper.reap
        taken <- claimBy(queueOf())
        renewed <- heartbeat.beat(List(kept, lost).map(noProgress))
        holder <- hourRow(taken.attempt).map(_.holder)
      yield
        assertEquals(renewed, Set(kept.attempt))
        assertNotEquals(holder, Some(instance))

  test("a heartbeat stops renewing an hour when its replay is stopped"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        replay <- replayOf("2026120800")
        claimed <- claimBy(queueOf(instance))
        whileRunning <- heartbeat.beat(List(noProgress(claimed)))
        _ <- sql"UPDATE replay SET status = 'stopped' WHERE id = $replay".update.run.transact(transactor)
        _ <- expireLease(claimed.attempt)
        onceStopped <- heartbeat.beat(List(noProgress(claimed)))
        age <- leaseAge(claimed.attempt)
      yield
        assertEquals(whileRunning, Set(claimed.attempt))
        assertEquals(onceStopped, Set.empty[AttemptId])
        assert(age > settings.lease.toSeconds, age)

  test("a heartbeat renews no hour it was not told of, so a claim the instance never learned of expires"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- replayOf("2026120800")
        unknown <- claimBy(queueOf(instance))
        _ <- expireLease(unknown.attempt)
        renewed <- heartbeat.beat(Nil)
        age <- leaseAge(unknown.attempt)
      yield
        assertEquals(renewed, Set.empty[AttemptId])
        assert(age > settings.lease.toSeconds, age)

  test("an instance is in the registry from its first heartbeat until its heartbeat is closed"):
    val instance = UUID.randomUUID
    for
      duringItsLife <- heartbeatOf(instance).use(heartbeat => heartbeat.beat(Nil) *> heartbeat.beat(Nil) *> registry)
      afterwards <- registry
    yield
      assertEquals(duringItsLife, List((instance, 2)))
      assertEquals(afterwards, Nil)

  test("a heartbeat of a registered instance moves its sign of life forward"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- heartbeat.beat(Nil)
        _ <- sql"UPDATE instance SET heartbeat_at = now() - interval '1 hour' WHERE id = $instance".update.run
          .transact(transactor)
        _ <- heartbeat.beat(Nil)
        age <- sql"SELECT extract(epoch FROM now() - heartbeat_at)::float8 FROM instance WHERE id = $instance"
          .query[Double]
          .unique
          .transact(transactor)
      yield assert(age < settings.lease.toSeconds, age)

  test("the heartbeat has a connection of its own, whose statements end by the time of the next heartbeat"):
    val itsTimeout = Heartbeat
      .ownConnection(database, settings)
      .use(sql"SHOW statement_timeout".query[String].unique.transact(_))

    assertIO(itsTimeout, "10s")
