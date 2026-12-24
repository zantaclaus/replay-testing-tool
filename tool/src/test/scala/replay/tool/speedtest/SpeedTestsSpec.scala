package replay.tool.speedtest

import cats.effect.{Deferred, IO, Resource}
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Hour
import replay.tool.database.PostgresSuite
import replay.tool.settings.QueueSettings
import replay.tool.speedtest.SpeedTestFailure.{InstanceLost, InternalError, QueryTimeout}
import replay.tool.speedtest.SpeedTestSource.{S3, Warehouse}
import replay.tool.speedtest.SpeedTestStatus.{Done, Failed, Running}
import replay.tool.speedtest.SpeedTestStep.{Connect, Decode, Download, ListFiles}

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

class SpeedTestsSpec extends PostgresSuite:

  private val hour = Hour.parse("2026120800").get
  private val fromS3 = StartSpeedTest(S3, hour)
  private val counted =
    Measurement(
      List(StepTiming(ListFiles, 41), StepTiming(Download, 6120), StepTiming(Decode, 2480)),
      Right(RunCount(rows = 41627, bytes = 187321500))
    )

  private def queue(lease: FiniteDuration = 30.seconds, heartbeat: FiniteDuration = 10.seconds) =
    QueueSettings(hourAttempts = 3, lease = lease, heartbeat = heartbeat, poll = 2.seconds)

  private def speedTests(read: SpeedTests.Read, queue: QueueSettings = queue()): Resource[IO, SpeedTests] =
    SpeedTests.resource(transactor, UUID.randomUUID, queue, read)

  private def reads(measured: Measurement): SpeedTests.Read = (_, _) => IO.pure(measured)

  /** A read that does not end before the test lets it. */
  private def readsOnceLetGo(letGo: Deferred[IO, Unit]): SpeedTests.Read =
    (_, _) => letGo.get.timeout(30.seconds).as(counted)

  private def started(tests: SpeedTests, request: StartSpeedTest = fromS3): IO[UUID] =
    tests.start(request).map(_.fold(_ => fail("a speed test was already running"), _.id))

  private def ended(tests: SpeedTests, id: UUID): IO[SpeedTest] =
    (IO.sleep(20.millis) *> tests.get(id).map(_.get)).iterateUntil(_.status != Running).timeout(10.seconds)

  private def renewedPast(id: UUID, lease: FiniteDuration): IO[Unit] =
    val renewed =
      sql"SELECT heartbeat_at > requested_at + ${lease.toMillis} * interval '1 millisecond' FROM speed_test WHERE id = $id"
        .query[Boolean]
        .unique
        .transact(transactor)
    (IO.sleep(20.millis) *> renewed).iterateUntil(identity).timeout(10.seconds).void

  private def runningWithHeartbeat(age: FiniteDuration): IO[UUID] =
    val id = UUID.randomUUID
    sql"""INSERT INTO speed_test (id, source, hour, holder, heartbeat_at)
          VALUES ($id, 's3', ${hour.text}, ${UUID.randomUUID}, now() - ${age.toSeconds} * interval '1 second')""".update.run
      .transact(transactor)
      .as(id)

  test("a speed test that was started is running, with nothing measured yet, until its read ends"):
    for
      letGo <- Deferred[IO, Unit]
      shown <- speedTests(readsOnceLetGo(letGo)).use(tests => started(tests).flatMap(tests.get))
    yield
      assertEquals(shown.map(_.status), Some(Running))
      assertEquals(
        shown.map(test => (test.rows, test.bytes, test.steps, test.finishedAt)),
        Some((None, None, Nil, None))
      )

  test("a speed test whose read ends well is done, with its rows, its bytes and its step timings"):
    speedTests(reads(counted)).use: tests =>
      for
        id <- started(tests)
        shown <- ended(tests, id)
      yield
        assertEquals(shown.status, Done)
        assertEquals((shown.rows, shown.bytes), (Some(41627L), Some(187321500L)))
        assertEquals(shown.steps, counted.steps)
        assertEquals(shown.failure, None)
        assert(shown.finishedAt.isDefined)

  test("a speed test whose read fails is failed, with the fixed words and the steps that succeeded before"):
    val timedOut = Measurement(List(StepTiming(Connect, 85)), Left(QueryTimeout))

    speedTests(reads(timedOut)).use: tests =>
      for
        id <- started(tests, StartSpeedTest(Warehouse, hour))
        shown <- ended(tests, id)
      yield
        assertEquals((shown.status, shown.failure), (Failed, Some(QueryTimeout)))
        assertEquals(shown.steps, List(StepTiming(Connect, 85)))
        assertEquals((shown.rows, shown.bytes), (None, None))

  test("a speed test reads the source and the hour that were asked for"):
    val later = Hour.parse("2026120913").get
    val asked = StartSpeedTest(Warehouse, later)

    for
      read <- Deferred[IO, (SpeedTestSource, Hour)]
      shown <- speedTests((source, hour) => read.complete((source, hour)).as(counted)).use: tests =>
        started(tests, asked).flatMap(ended(tests, _))
      wasRead <- read.get
    yield
      assertEquals(wasRead, (Warehouse, later))
      assertEquals((shown.source, shown.hour), (Warehouse, later))

  test("a second speed test is refused while the instance is running one"):
    for
      letGo <- Deferred[IO, Unit]
      second <- speedTests(readsOnceLetGo(letGo)).use(tests => started(tests) *> tests.start(fromS3))
    yield assertEquals(second, Left(SpeedTests.AlreadyRunning))

  test("another instance can run a speed test while this one is running one"):
    for
      letGo <- Deferred[IO, Unit]
      other <- (speedTests(readsOnceLetGo(letGo)), speedTests(reads(counted))).tupled.use: (busy, free) =>
        started(busy) *> free.start(fromS3)
    yield assert(other.isRight)

  test("the next speed test can start once the one before has ended"):
    speedTests(reads(counted)).use: tests =>
      for
        first <- started(tests)
        _ <- ended(tests, first)
        next <- tests.start(fromS3)
      yield assert(next.isRight)

  test("a speed test whose read broke down is failed as an internal error, and the next can start"):
    speedTests((_, _) => IO.raiseError(new IllegalStateException)).use: tests =>
      for
        broken <- started(tests)
        shown <- ended(tests, broken)
        next <- (IO.sleep(20.millis) *> tests.start(fromS3)).iterateUntil(_.isRight).timeout(10.seconds)
      yield
        assert(next.isRight)
        assertEquals((shown.status, shown.failure, shown.steps), (Failed, Some(InternalError), Nil))

  test("a running speed test whose holder stopped renewing for longer than the lease reads as failed: instance lost"):
    for
      id <- runningWithHeartbeat(age = 40.seconds)
      shown <- speedTests(reads(counted), queue(lease = 30.seconds)).use(_.get(id))
    yield assertEquals(shown.map(test => (test.status, test.failure)), Some((Failed, Some(InstanceLost))))

  test("a running speed test whose holder renewed within the lease is still running"):
    for
      id <- runningWithHeartbeat(age = 20.seconds)
      shown <- speedTests(reads(counted), queue(lease = 30.seconds)).use(_.get(id))
    yield assertEquals(shown.map(test => (test.status, test.failure)), Some((Running, None)))

  test("a speed test that takes longer than the lease stays running, because its instance keeps renewing it"):
    val short = queue(lease = 300.millis, heartbeat = 100.millis)

    for
      letGo <- Deferred[IO, Unit]
      shown <- speedTests(readsOnceLetGo(letGo), short).use: tests =>
        started(tests).flatMap(id => renewedPast(id, short.lease) *> tests.get(id))
    yield assertEquals(shown.map(_.status), Some(Running))

  test("the speed test of an instance that stopped is cancelled and reads as failed: instance lost"):
    val short = queue(lease = 300.millis, heartbeat = 100.millis)

    for
      letGo <- Deferred[IO, Unit]
      id <- speedTests(readsOnceLetGo(letGo), short).use(started(_))
      shown <- speedTests(reads(counted), short).use(ended(_, id))
    yield assertEquals((shown.status, shown.failure), (Failed, Some(InstanceLost)))

  test("an id that no speed test has is no speed test"):
    assertIO(speedTests(reads(counted)).use(_.get(UUID.randomUUID)), None)

  test("the list holds the speed tests of every instance, newest first, and a lost one as failed"):
    speedTests(reads(counted)).use: tests =>
      for
        lost <- runningWithHeartbeat(age = 40.seconds)
        done <- started(tests)
        _ <- ended(tests, done)
        listed <- tests.list.map(_.speedTests)
      yield
        assertEquals(listed.map(_.id).filter(Set(lost, done)), List(done, lost))
        assertEquals(listed.find(_.id == lost).flatMap(_.failure), Some(InstanceLost))

  test("the list holds no more than the latest hundred speed tests"):
    val many = List.fill(101)(runningWithHeartbeat(age = 1.second)).sequence_

    assertIO(many *> speedTests(reads(counted)).use(_.list).map(_.speedTests.size), 100)
