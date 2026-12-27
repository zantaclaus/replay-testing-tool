package replay.tool.worker

import cats.effect.std.Queue
import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import doobie.{ConnectionIO, FC, Transactor, WeakAsync}
import replay.domain.{Differences, NonMatchRun, Position, Reason}
import replay.protocol.{AttemptId, HourFailure, StartFailure}
import replay.tool.Eventually.eventuallySeen
import replay.tool.{CapturedLogs, TestSettings}
import replay.tool.images.{ImageFailure, RegistryFault}
import replay.tool.queue.{Heartbeat, HourCoverage, HourQueue, HourRow, QueueSuite, StoredHours}
import replay.tool.settings.QueueSettings
import replay.tool.supervisor.HourOutcome.{Failed, JvmLost, ProtocolMismatch, StartFailed}
import replay.tool.supervisor.{AttemptProgress, JvmLoss, ReplayedHour}
import replay.tool.vocabulary.ReportWarning

import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.duration.DurationInt

/** Workers on a real queue, with replay JVMs that live in the test. */
class WorkerSpec extends QueueSuite, StoredHours:

  private val replaySettings = TestSettings.replay

  /** The lease is what a worker waits before it judges the leases of others. Its own hours have that of `settings`. */
  private val quick = settings.copy(lease = 300.millis, heartbeat = 100.millis, poll = 50.millis)

  private type Bind = UUID => Resource[IO, Either[ImageFailure, Binding]]

  private def worker(
      bind: Bind,
      finalizeOne: IO[Boolean] = IO.pure(false),
      timing: QueueSettings = quick,
      database: Transactor[IO] = transactor
  ): Resource[IO, Worker] =
    val instance = UUID.randomUUID
    Heartbeat
      .resource(this.database, settings, instance, replaySettings.hoursInFlight)
      .evalMap: heartbeat =>
        val queue = HourQueue(database, instance, settings.copy(retryPause = timing.retryPause, poll = 10.millis))
        Pulse.create.flatMap(Worker.create(queue, heartbeat, reaper, finalizeOne, bind, replaySettings, timing, _))

  /** An instance that works and, at the end, shuts down in order. */
  private def working(bind: Bind): Resource[IO, Unit] = worker(bind).flatMap(Worker.resource)

  /** An instance that works and, at the end, is gone without a word, as after a crash. */
  private def crashing(bind: Bind): Resource[IO, Unit] = worker(bind).flatMap(_.run.background).void

  /** A bind that goes wrong the first time it is asked, and then gives the JVMs of the test. */
  private def failingOnce(jvms: FakeJvms, failure: Resource[IO, Either[ImageFailure, Binding]]): IO[Bind] =
    IO.ref(true)
      .map: first =>
        replay => Resource.eval(first.getAndSet(false)).flatMap(if _ then failure else jvms.bind(replay))

  private def hourRows(replay: UUID, hours: List[String]): IO[List[HourRow]] =
    hours.traverse(text => hourRow(replay, hour(text)))

  private def allEnded(replay: UUID, hours: List[String], status: String): IO[List[HourRow]] =
    eventuallySeen(hourRows(replay, hours))(_.forall(_.status == status))

  private def causes(replay: UUID, text: String): IO[List[Option[String]]] =
    attemptRows(replay, hour(text)).map(_.map(_.cause))

  private def firstStarted(jvms: FakeJvms): IO[AttemptId] =
    eventuallySeen(jvms.whatWasAsked)(_.started.nonEmpty).map(_.started.head)

  /** Returns once a heartbeat that began after this was called has been acted on: the first one seen may have begun
    * before, the second has not, and the third begins when the second is over.
    */
  private def aHeartbeatIsOver: IO[Unit] =
    val renewed = sql"SELECT max(lease_until) FROM instance".query[Option[Instant]].unique.transact(transactor)
    renewed.flatMap(before => eventuallySeen(renewed)(_ != before)).replicateA_(3)

  /** Keeps these hours from being saved for as long as `test` runs, by holding their rows. */
  private def whileNoSaveGoesThrough[A](replay: UUID, hours: List[String])(test: IO[A]): IO[A] =
    val held = hours.traverse_ : hour =>
      sql"SELECT 1 FROM replay_hour WHERE replay_id = $replay AND hour = $hour FOR UPDATE".query[Int].unique
    WeakAsync.liftIO[ConnectionIO].use(lift => (held *> lift.liftIO(test)).transact(transactor))

  private val unreachable = ImageFailure.RegistryFailed(RegistryFault.Unreachable("java.net.ConnectException"))

  private val sixHours = (0 until 6).toList.map(hourOfDay => f"20261208$hourOfDay%02d")

  test("two instances finish a replay, and every hour is saved exactly once"):
    for
      jvms <- FakeJvms.replaying
      replay <- replayOf(sixHours*)
      _ <- (working(jvms.bind), working(jvms.bind)).tupled.surround(allEnded(replay, sixHours, "finished"))
      attempts <- sixHours.flatTraverse(text => attemptRows(replay, hour(text)))
      matched <- sql"SELECT sum(matched)::bigint FROM replay_hour WHERE replay_id = $replay"
        .query[Long]
        .unique
        .transact(transactor)
    yield
      assertEquals(attempts.map(attempt => (attempt.number, attempt.cause)), List.fill(6)((1, Some("saved"))))
      assertEquals(matched, 6 * FakeJvms.replayed.counts.matched)

  test("everything the JVM says of a replayed hour is saved with it"):
    for
      jvms <- FakeJvms.create(attempt => IO.pure(ReplayedHour.outcome(attempt)))
      replay <- replayOf("2026120800")
      _ <- working(jvms.bind).surround(allEnded(replay, List("2026120800"), "finished"))
      attempt = AttemptId(replay, hour("2026120800"), number = 1)
      counts <- storedCounts(attempt)
      groups <- storedGroups(attempt)
      runs <- storedNonMatchRuns(attempt)
      ruleHits <- storedRuleHits(attempt)
      coverage <- storedCoverage(attempt)
    yield
      assertEquals(counts, ReplayedHour.counts)
      assertEquals(groups, ReplayedHour.groups.map(group => group.reason -> group.runs))
      assertEquals(runs, ReplayedHour.nonMatchRuns(attempt))
      assertEquals(ruleHits, ReplayedHour.ruleHits)
      assertEquals(coverage, (Some(ReplayedHour.coverage.toList), None))

  test("an hour held by an instance that crashed is replayed by another once its lease has run out"):
    for
      crashed <- FakeJvms.holding
      alive <- FakeJvms.replaying
      replay <- replayOf("2026120800")
      held <- crashing(crashed.bind).surround(firstStarted(crashed))
      _ <- expireLease(held)
      _ <- working(alive.bind).surround(allEnded(replay, List("2026120800"), "finished"))
      attempts <- causes(replay, "2026120800")
    yield assertEquals(attempts, List(Some("lease lost"), Some("saved")))

  test("an hour whose replay JVM was lost is replayed again, alone, in a new JVM"):
    for
      jvms <- FakeJvms.create: attempt =>
        IO.pure(if attempt.number == 1 then JvmLost(JvmLoss.Exited(1)) else FakeJvms.replayed)
      replay <- replayOf("2026120800")
      rows <- working(jvms.bind).surround(allEnded(replay, List("2026120800"), "finished"))
      attempts <- causes(replay, "2026120800")
      asked <- jvms.whatWasAsked
    yield
      assertEquals(attempts, List(Some("jvm lost"), Some("saved")))
      assertEquals(rows.map(_.solo), List(true))
      assertEquals(asked.bound, Vector(replay, replay))

  test("a replay whose JVM cannot start fails all its hours at once, and no JVM is started for it again"):
    val hours = List("2026120800", "2026120801", "2026120802")
    for
      jvms <- FakeJvms.create: attempt =>
        sql"SELECT min(requested_at) = (SELECT requested_at FROM replay WHERE id = ${attempt.replay}) FROM replay"
          .query[Boolean]
          .unique
          .transact(transactor)
          .map(isTheFirst =>
            if isTheFirst then StartFailed(StartFailure.AdapterNotLoaded, fault = None) else FakeJvms.replayed
          )
      replay <- replayOf(hours*)
      next <- replayOf("2026120900")
      rows <- working(jvms.bind).surround:
        allEnded(next, List("2026120900"), "finished") *> hourRows(replay, hours)
      attempts <- hours.flatTraverse(causes(replay, _))
      asked <- jvms.whatWasAsked
    yield
      assertEquals(rows.map(row => (row.status, row.failure)), List.fill(3)(("failed", Some("adapter not loaded"))))
      // The worker may have claimed a second hour before the JVM answered for the first.
      assertEquals(attempts.distinct, List(Some("hour failed")))
      assertEquals(asked.bound, Vector(replay, next))

  test("a replay whose JVM speaks another protocol fails hour by hour, in the one JVM that was started"):
    val hours = List("2026120800", "2026120801")
    for
      jvms <- FakeJvms.create(_ => IO.pure(ProtocolMismatch(engine = Some(2), tool = 1)))
      replay <- replayOf(hours*)
      rows <- working(jvms.bind).surround(allEnded(replay, hours, "failed"))
      asked <- jvms.whatWasAsked
    yield
      assertEquals(rows.map(row => (row.failure, row.attempt)), List.fill(2)((Some("protocol mismatch"), 1)))
      assertEquals(asked.bound, Vector(replay))

  test("of an hour the replay JVM could not read, the log has the failure and the class of what was thrown"):
    val unreadable = Failed(HourFailure.UnreadableExport, Some("org.apache.parquet.io.InvalidRecordException"))
    for
      jvms <- FakeJvms.create(_ => IO.pure(unreadable))
      replay <- replayOf("2026120800")
      captured <- CapturedLogs.during(working(jvms.bind).surround(allEnded(replay, List("2026120800"), "failed")))
    yield assert(
      captured.logs.exists(
        _.contains("hour 2026120800: unreadable export: org.apache.parquet.io.InvalidRecordException")
      ),
      captured.logs
    )

  test("an hour of a replay that is stopped is cancelled in the JVM, and its attempt ends as stopped"):
    for
      jvms <- FakeJvms.holding
      replay <- replayOf("2026120800")
      attempts <- working(jvms.bind).surround:
        for
          started <- firstStarted(jvms)
          _ <- stop(replay)
          _ <- eventuallySeen(jvms.whatWasAsked)(_.cancelled.contains(started))
          attempts <- eventuallySeen(causes(replay, "2026120800"))(_.forall(_.isDefined))
        yield attempts
      row <- hourRow(replay, hour("2026120800"))
    yield
      assertEquals(attempts, List(Some("stopped")))
      assertEquals(row.status, "stopped")

  test("an hour whose replay is stopped while its JVM starts is cancelled in the JVM as soon as that is up"):
    for
      isUp <- IO.deferred[Unit]
      jvms <- FakeJvms.create(_ => IO.never, starting = isUp.get)
      replay <- replayOf("2026120800")
      asked <- working(jvms.bind).surround:
        for
          _ <- eventuallySeen(jvms.whatWasAsked)(_.bound.nonEmpty)
          _ <- stop(replay) *> aHeartbeatIsOver
          _ <- isUp.complete(())
          asked <- eventuallySeen(jvms.whatWasAsked)(_.cancelled.nonEmpty)
        yield asked
      row <- hourRow(replay, hour("2026120800"))
      attempts <- causes(replay, "2026120800")
    yield
      assertEquals(asked.cancelled, asked.started.toSet)
      assertEquals((row.status, attempts), ("stopped", List(Some("stopped"))))

  test("of an hour that was replayed and no longer held, the log says that nothing was written"):
    for
      answer <- IO.deferred[Unit]
      jvms <- FakeJvms.create(_ => answer.get.as(FakeJvms.replayed))
      replay <- replayOf("2026120800")
      lines <- CapturedLogs.reading: logged =>
        worker(jvms.bind, timing = quick.copy(heartbeat = 1.hour))
          .flatMap(Worker.resource)
          .surround:
            firstStarted(jvms) *> stop(replay) *> answer.complete(()) *>
              eventuallySeen(logged)(_.exists(_.contains("nothing written")))
    yield assert(
      lines.exists(_.contains(s"replay $replay hour 2026120800: lease lost or replay stopped, nothing written")),
      lines
    )

  test("an instance that shuts down cancels its hours and gives them back without spending an attempt"):
    for
      jvms <- FakeJvms.holding
      replay <- replayOf("2026120800")
      started <- working(jvms.bind).surround(firstStarted(jvms))
      row <- hourRow(replay, hour("2026120800"))
      attempts <- causes(replay, "2026120800")
      asked <- jvms.whatWasAsked
    yield
      assertEquals(row, HourRow("queued", None, holder = None, attempt = 1, failedAttempts = 0, solo = false))
      assertEquals(attempts, List(Some("released")))
      assertEquals(asked.cancelled, Set(started))

  test("two queued replays are replayed one after the other, the older first, each in one JVM"):
    val olderHours = List("2026120800", "2026120801", "2026120802")
    val newerHours = List("2026120900", "2026120901", "2026120902")
    for
      jvms <- FakeJvms.replaying
      older <- replayOf(olderHours*)
      newer <- replayOf(newerHours*)
      _ <- working(jvms.bind).surround(allEnded(newer, newerHours, "finished"))
      asked <- jvms.whatWasAsked
    yield
      assertEquals(asked.started.map(_.replay), Vector.fill(3)(older) ++ Vector.fill(3)(newer))
      assertEquals(asked.bound, Vector(older, newer))

  test("a replay whose image is not in the registry fails with image unavailable, and no hour of it is started"):
    val hours = List("2026120800", "2026120801")
    for
      replay <- replayOf(hours*)
      rows <- working(_ => Resource.pure(Left(ImageFailure.UnknownImage))).surround(allEnded(replay, hours, "failed"))
    yield assertEquals(rows.map(_.failure), List.fill(2)(Some("image unavailable")))

  test("an hour whose image could not be pulled is replayed once the registry answers"):
    for
      jvms <- FakeJvms.replaying
      bind <- failingOnce(jvms, Resource.pure(Left(unreachable)))
      replay <- replayOf("2026120800")
      _ <- working(bind).surround(allEnded(replay, List("2026120800"), "finished"))
      attempts <- attemptRows(replay, hour("2026120800"))
    yield assertEquals(
      attempts.map(attempt => (attempt.cause, attempt.failure)),
      List((Some("not replayed"), Some("image unavailable")), (Some("saved"), None))
    )

  test("a registry that stays down for many retry pauses costs no hour an attempt"):
    val hours = List("2026120800", "2026120801", "2026120802")
    val pause = quick.poll
    val outage = pause * 12
    for
      jvms <- FakeJvms.replaying
      start <- IO.monotonic
      bind = (replay: UUID) =>
        Resource
          .eval(IO.monotonic.map(_ - start < outage))
          .flatMap(down => if down then Resource.pure(Left(unreachable)) else jvms.bind(replay))
      replay <- replayOf(hours*)
      rows <- worker(bind, timing = quick.copy(retryPause = pause))
        .flatMap(Worker.resource)
        .surround(allEnded(replay, hours, "finished"))
      firstHour <- causes(replay, hours.head)
    yield
      assertEquals(rows.map(_.failedAttempts), List(0, 0, 0))
      assert(firstHour.count(_.contains("not replayed")) > 1, firstHour)

  test(
    "an instance that gets no replay JVM up spends no attempt, claims no other hour, and leaves them to a healthy one"
  ):
    val hours = List("2026120800", "2026120801")
    for
      healthy <- FakeJvms.replaying
      tried <- IO.ref(0)
      sickBind = (_: UUID) => Resource.eval(tried.update(_ + 1).as(Right(FakeJvms.lostAtStart(JvmLoss.Exited(1)))))
      replay <- replayOf(hours*)
      seen <- worker(sickBind, timing = quick.copy(retryPause = 1.hour))
        .flatMap(Worker.resource)
        .surround:
          for
            first <- eventuallySeen(attemptRows(replay, hour(hours.head)))(_.exists(_.cause.isDefined))
            rows <- working(healthy.bind).surround(allEnded(replay, hours, "finished"))
            triedInAll <- tried.get
          yield (first.head, rows, triedInAll)
    yield
      val (first, rows, triedInAll) = seen
      assertEquals((first.cause, first.failure), (Some("not replayed"), Some("exited 1")))
      assertEquals(rows.map(row => (row.failedAttempts, row.solo)), List.fill(2)((0, false)))
      assertEquals(triedInAll, 1)

  test("after a bucket that did not answer an instance claims nothing until its pause is over"):
    val inFlight = sixHours.take(replaySettings.hoursInFlight)
    for
      answer <- IO.deferred[Unit]
      polls <- IO.ref(0)
      jvms <- FakeJvms.create(_ => answer.get.as(Failed(HourFailure.BucketUnreachable, exception = None)))
      replay <- replayOf(sixHours*)
      logs <- CapturedLogs.reading: logged =>
        worker(jvms.bind, finalizeOne = polls.update(_ + 1).as(false), timing = quick.copy(retryPause = 1.hour))
          .flatMap(Worker.resource)
          .surround:
            for
              _ <- eventuallySeen(jvms.whatWasAsked)(_.started.size == inFlight.size)
              _ <- answer.complete(())
              _ <- eventuallySeen(inFlight.traverse(causes(replay, _)))(_.forall(_.contains(Some("not replayed"))))
              before <- polls.get
              _ <- eventuallySeen(polls.get)(_ >= before + 5)
              logs <- logged
            yield logs
      asked <- jvms.whatWasAsked
    yield
      assertEquals(asked.started.map(_.hour.text).sorted.toList, inFlight)
      assertEquals(logs.count(_.contains("claims nothing for 3600000 ms")), 1)

  test(
    "an hour whose JVM could not be asked for goes back without spending an attempt, and is replayed at the next poll"
  ):
    val recorded = "run-2026120800-000017"
    for
      jvms <- FakeJvms.replaying
      bind <- failingOnce(jvms, Resource.eval(IO.raiseError(IllegalStateException(recorded))))
      replay <- replayOf("2026120800")
      captured <- CapturedLogs.during(working(bind).surround(allEnded(replay, List("2026120800"), "finished")))
      attempts <- causes(replay, "2026120800")
    yield
      assertEquals(captured.result.map(_.failedAttempts), List(0))
      assertEquals(attempts, List(Some("not replayed"), Some("saved")))
      assert(captured.logs.exists(_.contains("not started: java.lang.IllegalStateException")), captured.logs)
      assert(!captured.logs.exists(_.contains(recorded)), captured.logs)

  test("a second hour is started as soon as the JVM has answered for the first, before the first is saved"):
    val hours = List("2026120800", "2026120801", "2026120802")
    val inFlight = hours.take(replaySettings.hoursInFlight)
    for
      answer <- IO.deferred[Unit]
      jvms <- FakeJvms.create(_ => answer.get.as(FakeJvms.replayed))
      replay <- replayOf(hours*)
      _ <- working(jvms.bind).surround:
        eventuallySeen(jvms.whatWasAsked)(_.started.size == inFlight.size) *>
          whileNoSaveGoesThrough(replay, inFlight):
            answer.complete(()) *> eventuallySeen(jvms.whatWasAsked, within = 3.seconds)(_.started.size == hours.size)
          *> allEnded(replay, hours, "finished")
      attempts <- hours.flatTraverse(causes(replay, _))
    yield assertEquals(attempts, List.fill(hours.size)(Some("saved")))

  test("the next hour is started as soon as the JVM says the first is nearly read, long before the next poll"):
    val rowGroup = NextStep.RowGroupRuns
    val notBegun = AttemptProgress(runsDone = 0, runsTotal = Some(2 * rowGroup))
    val farFromRead = AttemptProgress(runsDone = 1, runsTotal = Some(2 * rowGroup))
    val nearlyRead = AttemptProgress(runsDone = rowGroup + 1, runsTotal = Some(2 * rowGroup))
    for
      progress <- IO.ref(notBegun)
      moved <- Queue.unbounded[IO, Unit]
      looks <- IO.ref(0)
      jvms <- FakeJvms.create(_ => IO.never, said = FakeJvms.Said(looks.update(_ + 1) *> progress.get, moved.take))
      // With no heartbeat in the way, only the claim loop looks at the progress. It looks, then acts, then looks
      // again: once it has looked a second time, whatever the first look led to has happened.
      lookedTwice = looks.get
        .flatMap(before => moved.offer(()) *> eventuallySeen(looks.get, within = 5.seconds)(_ > before))
        .replicateA_(2)
      startedHours = jvms.whatWasAsked.map(_.started.map(_.hour.text))
      _ <- replayOf("2026120800", "2026120801")
      started <- worker(jvms.bind, timing = quick.copy(poll = 1.minute, heartbeat = 1.minute))
        .flatMap(Worker.resource)
        .surround:
          for
            _ <- firstStarted(jvms)
            _ <- progress.set(farFromRead)
            whileFarFromRead <- lookedTwice *> startedHours
            _ <- progress.set(nearlyRead) *> moved.offer(())
            onceNearlyRead <- eventuallySeen(startedHours, within = 5.seconds)(_.size == 2)
          yield (whileFarFromRead, onceNearlyRead)
    yield assertEquals(started, (Vector("2026120800"), Vector("2026120800", "2026120801")))

  test("of an hour the database refused to save, the log has the SQL state and no run of it"):
    val run = NonMatchRun(Position(file = 0, row = 17), "run-2026120800-000017", Reason.timeout, Differences.none)
    val sameRunTwice = FakeJvms.replayed.copy(nonMatchRuns = List(run, run))
    for
      jvms <- FakeJvms.create(_ => IO.pure(sameRunTwice))
      _ <- replayOf("2026120800")
      lines <- CapturedLogs.reading: logged =>
        working(jvms.bind).surround(eventuallySeen(logged)(_.exists(_.contains("hour not saved (SQL state 23505)"))))
    yield assert(!lines.exists(_.contains(run.runId)), lines)

  test("an ending the database refuses for good is logged with the class of the error alone, and the lease ends it"):
    val notEnded = "hour 2026120800: not ended: java.sql.SQLException"
    val recorded = "run-2026120800-000017"
    for
      answer <- IO.deferred[Unit]
      jvms <- FakeJvms.create(_ => answer.get.as(Failed(HourFailure.NoExport, exception = None)))
      replay <- replayOf("2026120800")
      refuses = AtomicBoolean(false)
      refused = FC.delay(refuses.get).flatMap(FC.raiseError[Unit](SQLException(recorded, "42501")).whenA)
      refusing = Transactor.before.modify(transactor, refused *> _)
      lines <- CapturedLogs.reading: logged =>
        worker(jvms.bind, database = refusing)
          .flatMap(Worker.resource)
          .surround:
            for
              held <- firstStarted(jvms)
              _ <- IO(refuses.set(true)) *> answer.complete(())
              _ <- eventuallySeen(logged)(_.exists(_.contains(notEnded)))
              _ <- IO(refuses.set(false)) *> expireLease(held)
              _ <- allEnded(replay, List("2026120800"), "failed")
              lines <- logged
            yield lines
      attempts <- causes(replay, "2026120800")
    yield
      assertEquals(attempts, List(Some("lease lost"), Some("hour failed")))
      assert(!lines.exists(_.contains(recorded)), lines)

  test("an instance that has just started takes no hour whose lease ran out: its holder may be about to renew it"):
    for
      holder <- FakeJvms.holding
      idle <- FakeJvms.replaying
      polls <- IO.ref(0)
      _ <- replayOf("2026120800")
      held <- crashing(holder.bind).surround(firstStarted(holder))
      _ <- expireLease(held)
      _ <- worker(idle.bind, finalizeOne = polls.update(_ + 1).as(false), timing = quick.copy(lease = 1.hour))
        .flatMap(Worker.resource)
        .surround(eventuallySeen(polls.get)(_ >= 5))
      row <- hourRow(held)
    yield assertEquals((row.status, row.failedAttempts), ("running", 0))

  test("a worker finalizes one replay after the other while there is one, long before the next poll"):
    for
      asked <- IO.ref(0)
      jvms <- FakeJvms.replaying
      thereIsOneTheFirstTimes = asked.updateAndGet(_ + 1).map(_ <= 3)
      _ <- worker(jvms.bind, finalizeOne = thereIsOneTheFirstTimes, timing = quick.copy(poll = 1.minute))
        .flatMap(Worker.resource)
        .surround(eventuallySeen(asked.get, within = 5.seconds)(_ == 4))
    yield ()

  test("the attempt a JVM was started for carries the time of the image and of the start, the next one none"):
    val hours = List("2026120800", "2026120801")
    for
      jvms <- FakeJvms.replaying
      replay <- replayOf(hours*)
      _ <- working(jvms.bind).surround(allEnded(replay, hours, "finished"))
      steps <- sql"""SELECT image_millis, jvm_start_millis, wait_millis, replay_millis
                     FROM hour_attempt WHERE replay_id = $replay ORDER BY hour"""
        .query[(Long, Long, Long, Long)]
        .to[List]
        .transact(transactor)
    yield
      val inTheJvm = FakeJvms.replayed.timings
      val (waiting, replaying) = (inTheJvm.waiting.toMillis, inTheJvm.replaying.toMillis)
      assertEquals(
        steps,
        List(
          (FakeJvms.imageTime.toMillis, FakeJvms.jvmStartTime.toMillis, waiting, replaying),
          (0L, 0L, waiting, replaying)
        )
      )

  test("an hour that recorded no coverage data is saved with what the report will say about it"):
    val agentFailed = HourCoverage.NotRecorded(ReportWarning.CoverageAgentFailed)
    for
      jvms <- FakeJvms.create(_ => IO.pure(FakeJvms.replayed), withoutData = agentFailed)
      replay <- replayOf("2026120800")
      _ <- working(jvms.bind).surround(allEnded(replay, List("2026120800"), "finished"))
      failure <- sql"SELECT coverage_failure FROM replay_hour WHERE replay_id = $replay"
        .query[Option[String]]
        .unique
        .transact(transactor)
    yield assertEquals(failure, Some("coverage agent failed"))

  test("an instance is in the registry of instances while it works, and not after it shut down"):
    val registered = sql"SELECT count(*)::int FROM instance".query[Int].unique.transact(transactor)
    for
      jvms <- FakeJvms.replaying
      whileWorking <- working(jvms.bind).surround(eventuallySeen(registered)(_ == 1))
      afterwards <- registered
    yield assertEquals((whileWorking, afterwards), (1, 0))
