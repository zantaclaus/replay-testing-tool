package replay.tool.worker

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.{AttemptId, StartFailure}
import replay.tool.images.{ImageFailure, RegistryFault}
import replay.tool.queue.{Heartbeat, HourCoverage, HourQueue, HourRow, QueueSuite}
import replay.tool.report.ReportWarning
import replay.tool.settings.{ByteSize, ReplaySettings}
import replay.tool.supervisor.HourOutcome.{JvmLost, ProtocolMismatch, StartFailed}
import replay.tool.supervisor.JvmLoss

import java.nio.file.Path
import java.util.UUID
import scala.concurrent.duration.DurationInt

/** Workers on a real queue, with replay JVMs that live in the test. */
class WorkerSpec extends QueueSuite:

  private val replaySettings = ReplaySettings(
    lanes = 4,
    hoursInFlight = 2,
    runTimeLimit = 30.seconds,
    maxNonMatchRuns = 10_000,
    jvmHeap = ByteSize.gigabytes(2),
    engineClassPath = Path.of("/opt/replay/engine"),
    jacocoAgent = Path.of("/opt/replay/jacocoagent.jar"),
    readyDeadline = 1.minute,
    readDeadline = 30.seconds,
    stopDeadline = 10.seconds,
    describeDeadline = 1.minute
  )

  private val quick = settings.copy(heartbeat = 100.millis, poll = 50.millis)

  private type Bind = UUID => Resource[IO, Either[ImageFailure, Binding]]

  private def worker(bind: Bind): Resource[IO, Worker] =
    val instance = UUID.randomUUID
    Heartbeat
      .resource(database, settings, instance, replaySettings.hoursInFlight)
      .evalMap: heartbeat =>
        val queue = HourQueue(transactor, instance, settings)
        Worker.create(queue, heartbeat, reaper, finalizeOne = IO.pure(false), bind, replaySettings, quick)

  /** An instance that works and, at the end, shuts down in order. */
  private def working(bind: Bind): Resource[IO, Unit] = worker(bind).flatMap(Worker.resource)

  /** An instance that works and, at the end, is gone without a word, as after a crash. */
  private def crashing(bind: Bind): Resource[IO, Unit] = worker(bind).flatMap(_.run.background).void

  private def eventually[A](look: IO[A])(holds: A => Boolean): IO[A] =
    (IO.sleep(20.millis) *> look).iterateUntil(holds).timeout(30.seconds)

  private def hourRows(replay: UUID, hours: List[String]): IO[List[HourRow]] =
    hours.traverse(text => hourRow(replay, hour(text)))

  private def allEnded(replay: UUID, hours: List[String], status: String): IO[List[HourRow]] =
    eventually(hourRows(replay, hours))(_.forall(_.status == status))

  private def causes(replay: UUID, text: String): IO[List[Option[String]]] =
    attemptRows(replay, hour(text)).map(_.map(_.cause))

  private def firstStarted(jvms: FakeJvms): IO[AttemptId] =
    eventually(jvms.whatWasAsked)(_.started.nonEmpty).map(_.started.head)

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
        IO.pure(if attempt.number == 1 then JvmLost(JvmLoss.Exited) else FakeJvms.replayed)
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
      jvms <- FakeJvms.create(_ => IO.pure(StartFailed(StartFailure.AdapterNotLoaded)))
      replay <- replayOf(hours*)
      rows <- working(jvms.bind).surround(allEnded(replay, hours, "failed") <* IO.sleep(quick.poll * 4))
      attempts <- hours.flatTraverse(causes(replay, _))
      asked <- jvms.whatWasAsked
    yield
      assertEquals(rows.map(_.failure), List.fill(3)(Some("adapter not loaded")))
      // The worker may have claimed a second hour before the JVM answered for the first.
      assertEquals(attempts.distinct, List(Some("hour failed")))
      assertEquals(asked.bound, Vector(replay))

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

  test("an hour of a replay that is stopped is cancelled in the JVM, and its attempt ends as stopped"):
    for
      jvms <- FakeJvms.holding
      replay <- replayOf("2026120800")
      attempts <- working(jvms.bind).surround:
        for
          started <- firstStarted(jvms)
          _ <- stop(replay)
          _ <- eventually(jvms.whatWasAsked)(_.cancelled.contains(started))
          attempts <- eventually(causes(replay, "2026120800"))(_.forall(_.isDefined))
        yield attempts
      row <- hourRow(replay, hour("2026120800"))
    yield
      assertEquals(attempts, List(Some("stopped")))
      assertEquals(row.status, "stopped")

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
    val unreachable = ImageFailure.RegistryFailed(RegistryFault.Unreachable("java.net.ConnectException"))
    for
      jvms <- FakeJvms.replaying
      asked <- IO.ref(0)
      bind = (replay: UUID) =>
        Resource
          .eval(asked.getAndUpdate(_ + 1))
          .flatMap(before => if before == 0 then Resource.pure(Left(unreachable)) else jvms.bind(replay))
      replay <- replayOf("2026120800")
      _ <- working(bind).surround(allEnded(replay, List("2026120800"), "finished"))
      attempts <- attemptRows(replay, hour("2026120800"))
    yield assertEquals(
      attempts.map(attempt => (attempt.cause, attempt.failure)),
      List((Some("hour failed"), Some("image unavailable")), (Some("saved"), None))
    )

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
    yield assertEquals(steps, List((1200L, 300L, 5L, 40L), (0L, 0L, 5L, 40L)))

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
      whileWorking <- working(jvms.bind).surround(eventually(registered)(_ == 1))
      afterwards <- registered
    yield assertEquals((whileWorking, afterwards), (1, 0))
