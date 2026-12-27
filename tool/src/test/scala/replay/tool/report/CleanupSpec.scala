package replay.tool.report

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.database.{EmptyDatabase, ReplayRows}
import replay.tool.report.Fixtures.*
import replay.tool.vocabulary.ReplayStatus

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

class CleanupSpec extends EmptyDatabase:

  private def cleanup(keepReplays: Option[FiniteDuration] = None): Cleanup = Cleanup(transactor, keepReplays)

  private def run[A](statement: ConnectionIO[A]): IO[A] = statement.transact(transactor)

  /** A replay of one finished hour, with one stored run and execution data. */
  private def replayWithInputs(status: ReplayStatus): ConnectionIO[UUID] =
    for
      replay <- insertReplay(status, coverage = true)
      _ <- insertFinishedHour(replay, midnight, matched = 9, statusChanged -> 1)
      _ <- insertRun(replay, midnight, row = 3, statusChanged)
      _ <- sql"UPDATE replay_hour SET coverage = ${Array[Byte](1, 2, 3)} WHERE replay_id = $replay".update.run
    yield replay

  private def endedReplay(ago: FiniteDuration = 1.minute): ConnectionIO[UUID] =
    replayWithInputs(ReplayStatus.Done).flatTap: replay =>
      sql"""UPDATE replay SET finished_at = now() - ${ago.toSeconds} * interval '1 second', report = '{}'::jsonb
            WHERE id = $replay""".update.run

  private def keptSource: ConnectionIO[Int] =
    sql"""INSERT INTO image_source (image_digest, path, source)
          VALUES (${ReplayRows.imageDigest}, 'com/example/Pricing.scala', 'object Pricing')
          ON CONFLICT DO NOTHING""".update.run

  /** The replay's stored runs, and its hours that have execution data. */
  private def inputs(replay: UUID): ConnectionIO[(Int, Int)] =
    sql"""SELECT (SELECT count(*)::int FROM non_match_run WHERE replay_id = $replay),
                 (SELECT count(coverage)::int FROM replay_hour WHERE replay_id = $replay)""".query[(Int, Int)].unique

  private val replays: ConnectionIO[Set[UUID]] = sql"SELECT id FROM replay".query[UUID].to[Set]

  private val sources: ConnectionIO[Int] = sql"SELECT count(*)::int FROM image_source".query[Int].unique

  test("once a replay has ended, its stored runs and its execution data go, and its counts and its report stay"):
    for
      replay <- run(endedReplay())
      didSomething <- cleanup().deleteOne
      left <- run(inputs(replay))
      kept <- run(
        sql"""SELECT matched, report IS NOT NULL FROM replay JOIN replay_hour ON replay_id = id WHERE id = $replay"""
          .query[(Long, Boolean)]
          .unique
      )
    yield
      assert(didSomething)
      assertEquals(left, (0, 0))
      assertEquals(kept, (9L, true))

  test("what finalize still has to read stays"):
    for
      replay <- run(replayWithInputs(ReplayStatus.Finalizing))
      didSomething <- cleanup().deleteOne
      left <- run(inputs(replay))
    yield assertEquals((didSomething, left), (false, (1, 1)))

  test("a replay is cleaned up once, one replay at a call"):
    for
      _ <- run(endedReplay() *> endedReplay())
      calls <- cleanup().deleteOne.replicateA(3)
    yield assertEquals(calls, List(true, true, false))

  test("without a time to keep them, ended replays stay for ever"):
    for
      replay <- run(endedReplay(ago = 1000.days))
      _ <- cleanup().deleteOne.replicateA_(2)
      left <- run(replays)
    yield assertEquals(left, Set(replay))

  test("a replay that ended longer ago than replays are kept goes, and a later one and an unfinished one stay"):
    for
      _ <- run(endedReplay(ago = 31.days))
      later <- run(endedReplay(ago = 29.days))
      unfinished <- run(insertReplay())
      _ <- cleanup(Some(30.days)).deleteOne.iterateWhile(identity)
      left <- run(replays)
    yield assertEquals(left, Set(later, unfinished))

  test("the kept sources of an image go with its last replay"):
    for
      _ <- run(endedReplay(ago = 40.days) *> endedReplay(ago = 31.days) *> keptSource)
      _ <- cleanup(Some(35.days)).deleteOne.iterateWhile(identity)
      whileOneHasTheImage <- run(sources)
      _ <- cleanup(Some(30.days)).deleteOne.iterateWhile(identity)
      onceNoneHasIt <- run(sources)
    yield assertEquals((whileOneHasTheImage, onceNoneHasIt), (1, 0))
