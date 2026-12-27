package replay.tool.queue

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.*
import replay.protocol.{HourGroup, HourTimings}
import replay.tool.vocabulary.ReportWarning

import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.DurationInt

class SaveSpec extends QueueSuite, StoredHours:

  private val totalDiffers = Reason(ReasonKind.Difference, "state:/lines/*/total")
  private val traceIdIgnored =
    Rule(RuleKind.Ignore, RulePattern.parse("call:*.*:request/traceId").get, approved = true, "generated")

  private def nonMatch(row: Long, reason: Reason): NonMatchRun =
    val differences = Differences.of(List(Difference(Path.state(List("lines", "0", "total")), DifferenceKind.Changed)))
    NonMatchRun(Position(file = 0, row), s"run-$row", reason, differences)

  private val result = HourResult(
    counts = VerdictCounts(matched = 7, expectedMismatch = 0, mismatch = 2, couldNotReplay = 1, replayErrors = 1),
    groups = List(
      HourGroup(totalDiffers, runs = 2, first = Position(file = 0, row = 3)),
      HourGroup(Reason.badInput, runs = 1, first = Position(file = 0, row = 5))
    ),
    nonMatchRuns = List(nonMatch(3, totalDiffers), nonMatch(5, Reason.badInput), nonMatch(8, totalDiffers)),
    ruleHits = RuleHits.oneRun(List(traceIdIgnored)),
    coverage = HourCoverage.Recorded(Array[Byte](1, 2, 3))
  )

  private val anotherResult = HourResult(
    counts = VerdictCounts(matched = 1, expectedMismatch = 0, mismatch = 0, couldNotReplay = 1, replayErrors = 1),
    groups = List(HourGroup(Reason.timeout, runs = 1, first = Position(file = 1, row = 0))),
    nonMatchRuns = List(NonMatchRun(Position(file = 1, row = 0), "run-late", Reason.timeout, Differences.none)),
    ruleHits = RuleHits.none,
    coverage = HourCoverage.Off
  )

  private val noSteps = AttemptSteps.none

  test("saving an hour finishes it and stores its counts, its progress and its rule hits"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      saved <- queue.save(claimed.attempt, result, noSteps)
      row <- hourRow(claimed.attempt)
      counts <- storedCounts(claimed.attempt)
      progress <- sql"SELECT runs_done, runs_total FROM replay_hour WHERE replay_id = ${claimed.attempt.replay}"
        .query[(Long, Option[Long])]
        .unique
        .transact(transactor)
      ruleHits <- storedRuleHits(claimed.attempt)
    yield
      assertEquals(saved, WriteResult.Written)
      assertEquals(row, HourRow("finished", None, holder = None, attempt = 1, failedAttempts = 0, solo = false))
      assertEquals(counts, result.counts)
      assertEquals(progress, (10L, Some(10L)))
      assertEquals(ruleHits, result.ruleHits)

  test("saving an hour stores its groups in the order sent and its non-Match runs by position"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.save(claimed.attempt, result, noSteps)
      groups <- storedGroups(claimed.attempt)
      runs <- storedNonMatchRuns(claimed.attempt)
    yield
      assertEquals(groups, result.groups.map(group => group.reason -> group.runs))
      assertEquals(runs, result.nonMatchRuns)

  test("the attempt that saved the hour ends as saved, with its steps and the time the save took"):
    val queue = queueOf()
    val steps = AttemptSteps(Some(1200.millis), Some(0.millis), Some(HourTimings(300.millis, 40.seconds)))
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.save(claimed.attempt, result, steps)
      attempts <- attemptRows(claimed.attempt)
      timed <- sql"""SELECT image_millis, jvm_start_millis, wait_millis, replay_millis
                     FROM hour_attempt WHERE replay_id = ${claimed.attempt.replay}"""
        .query[(Long, Long, Long, Long)]
        .unique
        .transact(transactor)
      saveMillis <- sql"SELECT save_millis FROM hour_attempt WHERE replay_id = ${claimed.attempt.replay}"
        .query[Option[Long]]
        .unique
        .transact(transactor)
    yield
      assertEquals(attempts.map(_.cause), List(Some("saved")))
      assertEquals(timed, (1200L, 0L, 300L, 40000L))
      assert(saveMillis.exists(_ >= 0), saveMillis)

  test("the coverage data an hour recorded is stored as it came"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.save(claimed.attempt, result, noSteps)
      coverage <- storedCoverage(claimed.attempt)
    yield assertEquals(coverage, (Some(List[Byte](1, 2, 3)), None))

  test("an hour that recorded no coverage is saved with the report warning that says why"):
    val queue = queueOf()
    val withoutCoverage = result.copy(coverage = HourCoverage.NotRecorded(ReportWarning.CoverageAgentFailed))
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.save(claimed.attempt, withoutCoverage, noSteps)
      coverage <- storedCoverage(claimed.attempt)
    yield assertEquals(coverage, (None, Some("coverage agent failed")))

  test("an hour of a replay without coverage is saved with no coverage data and no failure"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.save(claimed.attempt, result.copy(coverage = HourCoverage.Off), noSteps)
      coverage <- storedCoverage(claimed.attempt)
    yield assertEquals(coverage, (None, None))

  test("an hour whose runs all match is saved with no group and no non-Match run"):
    val queue = queueOf()
    val allMatch = HourResult(
      VerdictCounts.none.copy(matched = 10),
      groups = Nil,
      nonMatchRuns = Nil,
      RuleHits.none,
      HourCoverage.Off
    )
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      saved <- queue.save(claimed.attempt, allMatch, noSteps)
      counts <- storedCounts(claimed.attempt)
      groups <- storedGroups(claimed.attempt)
    yield
      assertEquals(saved, WriteResult.Written)
      assertEquals(counts, allMatch.counts)
      assertEquals(groups, Nil)

  test("a save from an attempt that lost its lease writes nothing"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- expireLease(claimed.attempt)
      _ <- reaper.reap
      saved <- queue.save(claimed.attempt, result, noSteps)
      row <- hourRow(claimed.attempt)
      counts <- storedCounts(claimed.attempt)
      groups <- storedGroups(claimed.attempt)
      runs <- storedNonMatchRuns(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(saved, WriteResult.NoLongerHeld)
      assertEquals(row.status, "queued")
      assertEquals(counts, VerdictCounts.none)
      assertEquals(groups, Nil)
      assertEquals(runs, Nil)
      assertEquals(attempts.map(_.cause), List(Some("lease lost")))

  test("two saves for one hour from different attempts leave exactly one set of rows"):
    val late = queueOf()
    val taker = queueOf()
    for
      _ <- replayOf("2026120800")
      lost <- claimBy(late)
      _ <- expireLease(lost.attempt)
      _ <- reaper.reap
      taken <- claimBy(taker)
      saved <- (late.save(lost.attempt, anotherResult, noSteps), taker.save(taken.attempt, result, noSteps)).parTupled
      counts <- storedCounts(taken.attempt)
      groups <- storedGroups(taken.attempt)
      runs <- storedNonMatchRuns(taken.attempt)
      attempts <- attemptRows(taken.attempt)
    yield
      assertEquals(saved, (WriteResult.NoLongerHeld, WriteResult.Written))
      assertEquals(counts, result.counts)
      assertEquals(groups, result.groups.map(group => group.reason -> group.runs))
      assertEquals(runs, result.nonMatchRuns)
      assertEquals(attempts.map(_.cause), List(Some("lease lost"), Some("saved")))

  test("an hour is saved once: a second save by the same attempt writes nothing"):
    val queue = queueOf()
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      first <- queue.save(claimed.attempt, result, noSteps)
      second <- queue.save(claimed.attempt, anotherResult, noSteps)
      runs <- storedNonMatchRuns(claimed.attempt)
    yield
      assertEquals((first, second), (WriteResult.Written, WriteResult.NoLongerHeld))
      assertEquals(runs, result.nonMatchRuns)

  test("a save that cannot store one of its runs stores nothing and fails without naming a run"):
    val queue = queueOf()
    val sameRunTwice = result.copy(nonMatchRuns = result.nonMatchRuns :+ result.nonMatchRuns.head)
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      refused <- queue.save(claimed.attempt, sameRunTwice, noSteps).attempt
      groups <- storedGroups(claimed.attempt)
      runs <- storedNonMatchRuns(claimed.attempt)
    yield
      assertEquals(refused.left.map(_.getMessage), Left("hour not saved (SQL state 23505)"))
      assertEquals(groups, Nil)
      assertEquals(runs, Nil)

  test("an hour the database refuses goes back to the queue at once, its attempt ended as not saved and used up"):
    val queue = queueOf()
    val sameRunTwice = result.copy(nonMatchRuns = result.nonMatchRuns :+ result.nonMatchRuns.head)
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queue)
      _ <- queue.save(claimed.attempt, sameRunTwice, noSteps).attempt
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 1, failedAttempts = 1, solo = false))
      assertEquals(attempts.map(_.cause), List(Some("not saved")))

  /** A database that answers the first `times` transactions with this SQL state. */
  private def failingAtFirst(sqlState: String, times: Int): Transactor[IO] =
    val left = AtomicInteger(times)
    val fails = FC.delay(left.getAndDecrement > 0).flatMap(FC.raiseError[Unit](SQLException("", sqlState)).whenA)
    Transactor.before.modify(transactor, fails *> _)

  private def queueOn(database: Transactor[IO], instance: UUID): HourQueue =
    HourQueue(database, instance, settings.copy(poll = 10.millis))

  for (sqlState, what) <- List("08006" -> "a lost connection", "40001" -> "a rollback", "55P03" -> "a lock timeout") do
    test(s"$what does not cost a replayed hour: it is saved at a later try"):
      val instance = UUID.randomUUID
      for
        _ <- replayOf("2026120800")
        claimed <- claimBy(queueOf(instance))
        saved <- queueOn(failingAtFirst(sqlState, times = 3), instance).save(claimed.attempt, result, noSteps)
        attempts <- attemptRows(claimed.attempt)
      yield
        assertEquals(saved, WriteResult.Written)
        assertEquals(attempts.map(_.cause), List(Some("saved")))

  test("a database that stays away is not asked for ever: the hour is left to its lease"):
    val instance = UUID.randomUUID
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queueOf(instance))
      away = failingAtFirst("08006", times = Int.MaxValue)
      refused <- queueOn(away, instance).save(claimed.attempt, result, noSteps).attempt
      row <- hourRow(claimed.attempt)
    yield
      assertEquals(refused.left.map(_.getMessage), Left("hour not saved (SQL state 08006)"))
      assertEquals(row.status, "running")
