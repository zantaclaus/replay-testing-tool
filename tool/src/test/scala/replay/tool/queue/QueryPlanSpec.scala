package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*

import replay.protocol.AttemptId
import replay.tool.database.ReplayRows
import replay.tool.health.Health

import java.util.UUID

/** The queue's polls must stay as cheap as the work in flight, however much history the tables hold. */
class QueryPlanSpec extends QueueSuite:

  private val instance = UUID.randomUUID

  /** 2,000 finished replays of five hours each, then one replay in flight, and fresh statistics. */
  private def busyQueue: IO[UUID] =
    val history =
      sql"""INSERT INTO replay
              (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage, status, finished_at)
            SELECT gen_random_uuid(), 'allocate-order', ${ReplayRows.imageCommit}, ${ReplayRows.imageDigest}, '2026120100', '2026120104', 4, true,
                   'done', now()
            FROM generate_series(1, 2000)""".update.run *>
        sql"""INSERT INTO replay_hour (replay_id, hour, status)
              SELECT r.id, '202612010' || h, 'finished' FROM replay r, generate_series(0, 4) h""".update.run
    for
      _ <- history.transact(transactor)
      replay <- replayOf("2026120800", "2026120801", "2026120802", "2026120803")
      _ <- claimBy(queueOf(instance))
      _ <- sql"ANALYZE replay, replay_hour".update.run.transact(transactor)
    yield replay

  private def planOf(statement: Fragment): IO[String] =
    (fr"EXPLAIN" ++ statement).query[String].to[List].transact(transactor).map(_.mkString("\n"))

  test("finding the oldest replay with hours to claim reads only unfinished replays and queued hours"):
    for
      _ <- busyQueue
      plan <- planOf(Claim.oldestReplayWithClaimableHours.toFragment)
    yield
      assert(plan.contains("replay_unfinished"), plan)
      assert(plan.contains("replay_hour_queued"), plan)

  test("a claim reads only queued hours"):
    for
      replay <- busyQueue
      plan <- planOf(Claim.nextHour(replay, instance, settings.lease, mayBeSolo = false).toFragment)
    yield assert(plan.contains("replay_hour_queued"), plan)

  test("a heartbeat reads only the hours in flight"):
    for
      replay <- busyQueue
      held = HeldHour(AttemptId(replay, hour("2026120800"), number = 1), runsDone = 0, runsTotal = None)
      plan <- planOf(Heartbeat.renew(instance, settings.lease, hoursInFlight = 2, List(held)).toFragment)
    yield assert(plan.contains("replay_hour_running"), plan)

  test("the reaper reads only the hours in flight"):
    for
      _ <- busyQueue
      plan <- planOf(Reaper.expireLeases(settings).toFragment)
    yield assert(plan.contains("replay_hour_running"), plan)

  test("the counts of the readiness read only queued hours and hours in flight"):
    for
      _ <- busyQueue
      plan <- planOf(Health.queueState.toFragment)
    yield
      assert(plan.contains("replay_hour_queued"), plan)
      assert(plan.contains("replay_hour_running"), plan)
