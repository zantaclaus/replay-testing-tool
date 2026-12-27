package replay.tool.report

import cats.effect.{Deferred, IO, Ref}
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.VerdictCounts
import replay.tool.CapturedLogs
import replay.tool.Eventually.eventuallySeen
import replay.tool.database.{Database, EmptyDatabase}
import replay.tool.queue.HourStatus
import replay.tool.report.Fixtures.*
import replay.tool.vocabulary.{ReplayStatus, ReportWarning, Totals}

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

class FinalizeSpec extends EmptyDatabase:

  private val oneHourReport =
    val totals = Totals(VerdictCounts.oneMatch)
    val hours = List(ReportHour(midnight, HourStatus.Finished, None, attempts = 1, totals, None, None, None))
    Report(totals, Nil, Nil, hours, Coverage.Off, Nil)

  /** A finalizer of a new instance that builds real reports. */
  private def finalizer(coverage: IO[CoverageOutcome] = IO.pure(CoverageOutcome(noGaps, Nil))): Finalize =
    Finalize(
      transactor,
      UUID.randomUUID,
      queue,
      examplesPerGroup = 3,
      (_, _) => IO.pure(Some(description())),
      _ => coverage
    )

  /** A finalizer of a new instance whose report is whatever `build` says. */
  private def finalizerThat(build: FinalizeClaim => IO[Report], heartbeat: FiniteDuration = queue.heartbeat): Finalize =
    new Finalize(transactor, UUID.randomUUID, queue.copy(heartbeat = heartbeat), build)

  private def run[A](statement: ConnectionIO[A]): IO[A] = statement.transact(transactor)

  private def allHoursEnded(status: ReplayStatus = ReplayStatus.Running, coverage: Boolean = false): IO[UUID] =
    run(insertReplay(status, coverage).flatTap(insertFinishedHour(_, midnight, matched = 9, statusChanged -> 1)))

  private def leaseRunsOut(replay: UUID): IO[Unit] =
    run(sql"UPDATE replay SET finalize_lease_until = now() - interval '1 second' WHERE id = $replay".update.run).void

  private def anotherInstanceTakes(replay: UUID): IO[Unit] =
    run(sql"""UPDATE replay
              SET finalize_holder = ${UUID.randomUUID}, finalize_lease_until = now() + interval '30 seconds',
                  finalize_attempts = finalize_attempts + 1
              WHERE id = $replay""".update.run).void

  private def leaseOf(replay: UUID): IO[Option[java.time.Instant]] =
    run(sql"SELECT finalize_lease_until FROM replay WHERE id = $replay".query[Option[java.time.Instant]].unique)

  test("a replay whose hours have all ended is finalized: done, with its report, and ended"):
    for
      replay <- allHoursEnded()
      didSomething <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assert(didSomething)
      assertEquals((ended.status, ended.failure, ended.finished), ("done", None, true))
      assertEquals(ended.report.map(_.groups.map(_.runs)), Some(List(1L)))

  test("the stored report leaves out a field that has no value"):
    for
      replay <- allHoursEnded()
      _ <- finalizer().finalizeOne
      stored <- run(sql"SELECT report::text FROM replay WHERE id = $replay".query[String].unique)
    yield assert(!stored.contains("null"))

  test("there is nothing to do when no replay has all its hours ended"):
    for
      replay <- run(insertReplay())
      _ <- run(insertHour(replay, midnight) *> insertHour(replay, midnight.next, HourStatus.Running))
      queued <- run(insertReplay())
      _ <- run(insertHour(queued, midnight, HourStatus.Failed) *> insertHour(queued, midnight.next, HourStatus.Queued))
      didSomething <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assert(!didSomething)
      assertEquals((ended.status, ended.finished, ended.attempts), ("running", false, 0))

  test("a replay is finalizing while its report is built"):
    def statusOf(replay: UUID) = run(sql"SELECT status FROM replay WHERE id = $replay".query[String].unique)

    for
      _ <- allHoursEnded()
      seen <- Ref.of[IO, Option[String]](None)
      _ <- finalizerThat(claim =>
        statusOf(claim.replay).flatMap(status => seen.set(Some(status))).as(oneHourReport)
      ).finalizeOne
      whileBuilding <- seen.get
    yield assertEquals(whileBuilding, Some("finalizing"))

  test("a replay of which no hour finished ends failed with no hour finished, and still has its report"):
    for
      replay <- run(insertReplay())
      _ <- run(insertHour(replay, midnight, HourStatus.Failed, failure = Some("no export")))
      _ <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((ended.status, ended.failure, ended.finished), ("failed", Some("no hour finished"), true))
      assertEquals(ended.report.map(_.hours.map(_.status)), Some(List(HourStatus.Failed)))

  test("a stopped replay gets a report of the hours that finished and stays stopped"):
    for
      replay <- allHoursEnded(ReplayStatus.Stopped)
      _ <- run(insertHour(replay, midnight.next, HourStatus.Stopped))
      _ <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((ended.status, ended.failure, ended.finished), ("stopped", None, true))
      assertEquals(ended.report.map(_.totals.counts.runs), Some(10L))
      assertEquals(ended.report.map(_.hours.map(_.status)), Some(List(HourStatus.Finished, HourStatus.Stopped)))

  test("a replay stopped before any hour was claimed gets a report and stays stopped"):
    for
      replay <- run(insertReplay(ReplayStatus.Stopped))
      _ <- run(insertHour(replay, midnight, HourStatus.Stopped))
      _ <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((ended.status, ended.finished), ("stopped", true))
      assert(ended.report.isDefined)

  test("the oldest replay is finalized first"):
    for
      older <- allHoursEnded()
      newer <- allHoursEnded()
      _ <- run(sql"UPDATE replay SET requested_at = now() - interval '1 hour' WHERE id = $older".update.run)
      _ <- finalizer().finalizeOne
      first <- run((ended(older), ended(newer)).tupled)
    yield assertEquals((first._1.finished, first._2.finished), (true, false))

  test("two instances that finalize at once build each report exactly once"):
    def oneReplay(builds: Ref[IO, Int]): IO[Unit] =
      val counting = (_: FinalizeClaim) => builds.update(_ + 1).as(oneHourReport)
      for
        replay <- allHoursEnded()
        before <- builds.get
        didSomething <- (finalizerThat(counting).finalizeOne, finalizerThat(counting).finalizeOne).parTupled
        after <- builds.get
        ended <- run(ended(replay))
      yield
        assertEquals(after - before, 1)
        assertEquals(didSomething.toList.count(identity), 1)
        assertEquals((ended.status, ended.attempts), ("done", 1))

    Ref.of[IO, Int](0).flatMap(builds => oneReplay(builds).replicateA_(50))

  test("a replay held by a live instance is left alone"):
    for
      replay <- allHoursEnded()
      _ <- anotherInstanceTakes(replay)
      didSomething <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assert(!didSomething)
      assertEquals((ended.finished, ended.attempts), (false, 1))

  test("a replay whose holder stopped renewing is taken over when the lease has run out"):
    for
      replay <- allHoursEnded()
      _ <- anotherInstanceTakes(replay)
      _ <- run(sql"UPDATE replay SET status = 'finalizing' WHERE id = $replay".update.run)
      _ <- leaseRunsOut(replay)
      didSomething <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assert(didSomething)
      assertEquals((ended.status, ended.attempts), ("done", 2))
      assert(ended.report.isDefined)

  test("the lease is renewed while the report is built"):
    def renewed(replay: UUID): IO[Unit] =
      leaseOf(replay).flatMap(claimedUntil => eventuallySeen(leaseOf(replay))(_ != claimedUntil)).void

    for
      replay <- allHoursEnded()
      _ <- finalizerThat(claim => renewed(claim.replay).as(oneHourReport), heartbeat = 50.millis).finalizeOne
      ended <- run(ended(replay))
    yield assertEquals(ended.status, "done")

  test("a finalizer whose lease was taken stops building and writes nothing"):
    for
      replay <- allHoursEnded()
      _ <- finalizerThat(claim => anotherInstanceTakes(claim.replay) *> IO.never, heartbeat = 50.millis).finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((ended.status, ended.finished, ended.attempts), ("finalizing", false, 2))
      assertEquals(ended.report, None)

  test("a report built after the lease was taken is not stored"):
    for
      replay <- allHoursEnded()
      _ <- finalizerThat(claim => anotherInstanceTakes(claim.replay).as(oneHourReport), heartbeat = 1.hour).finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((ended.status, ended.finished), ("finalizing", false))
      assertEquals(ended.report, None)

  test("a report built after another instance finalized the replay does not replace the stored one"):
    val takenAndFinalized = (claim: FinalizeClaim) =>
      leaseRunsOut(claim.replay) *> finalizer().finalizeOne.as(
        oneHourReport.copy(warnings = List(ReportWarning.DescribeFailed))
      )

    for
      replay <- allHoursEnded()
      _ <- finalizerThat(takenAndFinalized, heartbeat = 1.hour).finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals(ended.attempts, 2)
      assertEquals(ended.report.map(_.warnings), Some(Nil))

  test("a build that fails is not tried again before its lease has run out"):
    for
      replay <- allHoursEnded()
      failing = finalizerThat(_ => IO.raiseError(IllegalStateException()))
      first <- failing.finalizeOne
      second <- failing.finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((first, second), (true, false))
      assertEquals((ended.status, ended.finished, ended.attempts), ("finalizing", false, 1))

  test("a build that has not ended by its deadline is a failed attempt, and its lease is renewed no more"):
    val hangs = (_: FinalizeClaim) => IO.never[Report].uncancelable
    val finalize =
      new Finalize(transactor, UUID.randomUUID, queue.copy(heartbeat = 50.millis), hangs, buildDeadline = 200.millis)

    for
      replay <- allHoursEnded()
      logs <- CapturedLogs.during(finalize.finalizeOne).map(_.logs)
      _ <- leaseRunsOut(replay)
      _ <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assert(logs.exists(_.contains("finalize attempt 1 of 3 failed: java.util.concurrent.TimeoutException")), logs)
      assertEquals((ended.status, ended.attempts), ("done", 2))

  test("after three failed attempts the replay ends failed with finalize failed, and its hours keep their counts"):
    val failing = finalizerThat(_ => IO.raiseError(IllegalStateException()))
    val matchedOfHours = (replay: UUID) =>
      run(sql"SELECT sum(matched)::bigint FROM replay_hour WHERE replay_id = $replay".query[Long].unique)

    for
      replay <- allHoursEnded()
      attempts <- (failing.finalizeOne <* leaseRunsOut(replay)).replicateA(3)
      afterThree <- run(ended(replay))
      gaveUp <- failing.finalizeOne
      ended <- run(ended(replay))
      matched <- matchedOfHours(replay)
      again <- failing.finalizeOne
    yield
      assertEquals(attempts, List(true, true, true))
      assertEquals((afterThree.status, afterThree.finished, afterThree.attempts), ("finalizing", false, 3))
      assert(gaveUp)
      assertEquals((ended.status, ended.failure, ended.finished), ("failed", Some("finalize failed"), true))
      assertEquals(ended.report, None)
      assertEquals(matched, 9L)
      assert(!again)

  test("a third attempt that is still renewing its lease is not given up on"):
    for
      replay <- allHoursEnded()
      _ <- run(
        sql"""UPDATE replay SET status = 'finalizing', finalize_attempts = 3, finalize_holder = ${UUID.randomUUID},
                                       finalize_lease_until = now() + interval '30 seconds' WHERE id = $replay""".update.run
      )
      didSomething <- finalizer().finalizeOne
      ended <- run(ended(replay))
    yield
      assert(!didSomething)
      assertEquals((ended.status, ended.finished), ("finalizing", false))

  test("a stopped replay whose report could not be built stays stopped, with finalize failed"):
    val failing = finalizerThat(_ => IO.raiseError(IllegalStateException()))

    for
      replay <- allHoursEnded(ReplayStatus.Stopped)
      _ <- (failing.finalizeOne <* leaseRunsOut(replay)).replicateA_(3)
      _ <- failing.finalizeOne
      ended <- run(ended(replay))
    yield assertEquals((ended.status, ended.failure, ended.finished), ("stopped", Some("finalize failed"), true))

  test("an instance that shuts down while it builds gives the replay back without spending an attempt"):
    for
      replay <- allHoursEnded()
      building <- Deferred[IO, Unit]
      _ <- finalizerThat(_ => building.complete(()) *> IO.never).finalizeOne.background.surround(building.get)
      ended <- run(ended(replay))
      takenAtOnce <- finalizer().finalizeOne
    yield
      assertEquals((ended.attempts, ended.holder, ended.finished), (0, None, false))
      assert(takenAtOnce)

  test("coverage that fails does not fail finalize: the replay is done, with the warning in its report"):
    for
      replay <- allHoursEnded(coverage = true)
      _ <- finalizer(coverage = IO.raiseError(IllegalStateException())).finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals((ended.status, ended.attempts), ("done", 1))
      assertEquals(ended.report.map(_.coverage), Some(Coverage.NotMeasured))
      assertEquals(ended.report.map(_.warnings), Some(List(ReportWarning.CoverageAnalysisFailed)))

  test("coverage that comes with a warning does not fail finalize"):
    val warned = CoverageOutcome(Coverage.NotMeasured, List(ReportWarning.CoverageAgentFailed))

    for
      replay <- allHoursEnded(coverage = true)
      _ <- finalizer(coverage = IO.pure(warned)).finalizeOne
      ended <- run(ended(replay))
    yield
      assertEquals(ended.status, "done")
      assertEquals(ended.report.map(_.warnings), Some(List(ReportWarning.CoverageAgentFailed)))

  test("the log of a failed attempt and of failed coverage keeps the class of the error and never its message"):
    val recorded = "run-2026120800-000017"
    val bothFail =
      finalizer(coverage = IO.raiseError(IllegalStateException(recorded))).finalizeOne *>
        finalizerThat(_ => IO.raiseError(IllegalArgumentException(recorded))).finalizeOne

    for
      _ <- allHoursEnded(coverage = true)
      _ <- allHoursEnded()
      logs <- CapturedLogs.during(bothFail).map(_.logs)
    yield
      assert(logs.exists(_.contains("java.lang.IllegalStateException")), logs)
      assert(logs.exists(_.contains("java.lang.IllegalArgumentException")), logs)
      assert(!logs.exists(_.contains(recorded)), logs)

  test("a renewal of the lease that fails does not end the build: the report is stored all the same"):
    val heartbeat = 50.millis
    def whileTheReplayIsLocked(claim: FinalizeClaim): IO[Report] =
      val held = sql"SELECT 1 FROM replay WHERE id = ${claim.replay} FOR UPDATE".query[Int].unique *>
        sql"SELECT pg_sleep(${(heartbeat * 8).toMillis / 1000.0})".query[Unit].unique
      run(held).as(oneHourReport)

    Database
      .transactor(database.copy(lockTimeout = heartbeat))
      .use: impatient =>
        val finalize =
          new Finalize(impatient, UUID.randomUUID, queue.copy(heartbeat = heartbeat), whileTheReplayIsLocked)
        for
          replay <- allHoursEnded()
          logs <- CapturedLogs.during(finalize.finalizeOne).map(_.logs)
          ended <- run(ended(replay))
        yield
          assert(logs.exists(_.contains("finalize lease not renewed: org.postgresql.util.PSQLException")), logs)
          assertEquals((ended.status, ended.report.isDefined), ("done", true))
