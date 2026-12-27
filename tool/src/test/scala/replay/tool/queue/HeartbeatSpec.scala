package replay.tool.queue

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import doobie.{ConnectionIO, WeakAsync}
import replay.protocol.AttemptId
import replay.tool.database.StoredWords.given

import java.util.UUID

class HeartbeatSpec extends QueueSuite:

  private def heartbeatOf(instance: UUID): Resource[IO, Heartbeat] =
    Heartbeat.resource(database, settings, instance, hoursInFlight = 2)

  private def noProgress(claimed: ClaimedHour): HeldHour = HeldHour(claimed.attempt, runsDone = 0, runsTotal = None)

  private def leaseLeft(attempt: AttemptId): IO[Double] =
    sql"""SELECT extract(epoch FROM lease_until - now())::float8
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
        left <- leaseLeft(claimed.attempt)
        progress <- sql"SELECT runs_done, runs_total FROM replay_hour WHERE replay_id = ${claimed.attempt.replay}"
          .query[(Long, Option[Long])]
          .unique
          .transact(transactor)
      yield
        assertEquals(renewed, Set(claimed.attempt))
        assert(left > 0 && left <= settings.lease.toSeconds, left)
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

  test("an hour that is being saved holds up no other hour of the heartbeat, and is still held"):
    val instance = UUID.randomUUID
    def whileSaving[A](saving: AttemptId)(test: IO[A]): IO[A] =
      val lock = sql"""SELECT 1 FROM replay_hour
                       WHERE replay_id = ${saving.replay} AND hour = ${saving.hour} FOR UPDATE""".query[Int].unique
      WeakAsync.liftIO[ConnectionIO].use(lift => (lock *> lift.liftIO(test)).transact(transactor))
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- replayOf("2026120800", "2026120801")
        saving <- claimBy(queueOf(instance))
        replaying <- claimBy(queueOf(instance))
        _ <- expireLease(replaying.attempt)
        held <- whileSaving(saving.attempt)(heartbeat.beat(List(saving, replaying).map(noProgress)))
        left <- leaseLeft(replaying.attempt)
      yield
        assertEquals(held, Set(saving.attempt, replaying.attempt))
        assert(left > 0, left)

  test("a heartbeat stops renewing an hour when its replay is stopped"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        replay <- replayOf("2026120800")
        claimed <- claimBy(queueOf(instance))
        whileRunning <- heartbeat.beat(List(noProgress(claimed)))
        _ <- stop(replay)
        _ <- expireLease(claimed.attempt)
        onceStopped <- heartbeat.beat(List(noProgress(claimed)))
        left <- leaseLeft(claimed.attempt)
      yield
        assertEquals(whileRunning, Set(claimed.attempt))
        assertEquals(onceStopped, Set.empty[AttemptId])
        assert(left < 0, left)

  test("a heartbeat renews no hour it was not told of, so a claim the instance never learned of expires"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- replayOf("2026120800")
        unknown <- claimBy(queueOf(instance))
        _ <- expireLease(unknown.attempt)
        renewed <- heartbeat.beat(Nil)
        left <- leaseLeft(unknown.attempt)
      yield
        assertEquals(renewed, Set.empty[AttemptId])
        assert(left < 0, left)

  test("an instance is in the registry from its first heartbeat until its heartbeat is closed"):
    val instance = UUID.randomUUID
    for
      duringItsLife <- heartbeatOf(instance).use(heartbeat => heartbeat.beat(Nil) *> heartbeat.beat(Nil) *> registry)
      afterwards <- registry
    yield
      assertEquals(duringItsLife, List((instance, 2)))
      assertEquals(afterwards, Nil)

  test("a heartbeat of a registered instance renews its lease"):
    val instance = UUID.randomUUID
    heartbeatOf(instance).use: heartbeat =>
      for
        _ <- heartbeat.beat(Nil)
        _ <- sql"UPDATE instance SET lease_until = now() - interval '1 second' WHERE id = $instance".update.run
          .transact(transactor)
        _ <- heartbeat.beat(Nil)
        left <- sql"SELECT extract(epoch FROM lease_until - now())::float8 FROM instance WHERE id = $instance"
          .query[Double]
          .unique
          .transact(transactor)
      yield assert(left > 0 && left <= settings.lease.toSeconds, left)

  test("the heartbeat has a connection of its own, whose statements end by the time of the next heartbeat"):
    val itsTimeout = Heartbeat
      .ownConnection(database, settings)
      .use(sql"SHOW statement_timeout".query[String].unique.transact(_))

    assertIO(itsTimeout, "10s")
