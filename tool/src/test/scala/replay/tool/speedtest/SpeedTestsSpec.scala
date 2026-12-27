package replay.tool.speedtest

import cats.effect.{Deferred, IO, Resource}
import cats.syntax.all.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Fixtures.hour
import replay.domain.Hour
import replay.tool.Eventually.eventuallySeen
import replay.tool.TestSettings
import replay.tool.database.PostgresSuite
import replay.tool.settings.QueueSettings
import replay.tool.speedtest.SpeedTestFailure.{InstanceLost, InternalError, QueryTimeout}
import replay.tool.speedtest.SpeedTestSource.{S3, Warehouse}
import replay.tool.speedtest.SpeedTestStatus.{Done, Failed, Running}
import replay.tool.speedtest.SpeedTestStep.{Connect, Decode, Download, ListFiles}

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

class SpeedTestsSpec extends PostgresSuite:

  private val midnight = hour("2026120800")
  private val fromS3 = StartSpeedTest(S3, midnight)
  private val counted =
    Measurement(
      List(StepTiming(ListFiles, 41), StepTiming(Download, 6120), StepTiming(Decode, 2480)),
      Right(RunCount(rows = 41627, bytes = 187321500))
    )

  private def queue(heartbeat: FiniteDuration = 10.seconds) =
    TestSettings.queue.copy(lease = 30.seconds, heartbeat = heartbeat)

  private def speedTests(read: SpeedTests.Read, queue: QueueSettings = queue()): Resource[IO, SpeedTests] =
    SpeedTests.resource(transactor, queue, read)

  private def reads(measured: Measurement): SpeedTests.Read = (_, _) => IO.pure(measured)

  /** A read that does not end before the test lets it. */
  private def readsOnceLetGo(letGo: Deferred[IO, Unit]): SpeedTests.Read =
    (_, _) => letGo.get.timeout(30.seconds).as(counted)

  private def started(tests: SpeedTests, request: StartSpeedTest = fromS3): IO[UUID] =
    tests.start(request).map(_.fold(_ => fail("a speed test was already running"), _.id))

  private def ended(tests: SpeedTests, id: UUID): IO[SpeedTest] =
    eventuallySeen(tests.get(id).map(_.get))(_.status != Running)

  private def isExpired(id: UUID): IO[Boolean] =
    sql"SELECT lease_until < now() FROM speed_test WHERE id = $id".query[Boolean].unique.transact(transactor)

  /** Ends the lease on the database's clock, as when its holder has not renewed it for as long as it lasts. */
  private def expireLease(id: UUID): IO[Unit] =
    sql"UPDATE speed_test SET lease_until = now() - interval '1 second' WHERE id = $id".update.run
      .transact(transactor)
      .void

  private def runningWithLease(left: FiniteDuration): IO[UUID] =
    val id = UUID.randomUUID
    sql"""INSERT INTO speed_test (id, source, hour, lease_until)
          VALUES ($id, 's3', ${midnight.text}, now() + ${left.toSeconds} * interval '1 second')""".update.run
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
        id <- started(tests, StartSpeedTest(Warehouse, midnight))
        shown <- ended(tests, id)
      yield
        assertEquals((shown.status, shown.failure), (Failed, Some(QueryTimeout)))
        assertEquals(shown.steps, List(StepTiming(Connect, 85)))
        assertEquals((shown.rows, shown.bytes), (None, None))

  test("a speed test reads the source and the hour that were asked for"):
    val later = hour("2026120913")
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
    yield assertEquals(second, Left(SpeedTestRefusal.AlreadyRunning))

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
        next <- eventuallySeen(tests.start(fromS3))(_.isRight)
      yield
        assert(next.isRight)
        assertEquals((shown.status, shown.failure, shown.steps), (Failed, Some(InternalError), Nil))

  test("a running speed test whose holder let its lease run out reads as failed: instance lost"):
    for
      id <- runningWithLease(left = -(10.seconds))
      shown <- speedTests(reads(counted)).use(_.get(id))
    yield assertEquals(shown.map(test => (test.status, test.failure)), Some((Failed, Some(InstanceLost))))

  test("a running speed test whose lease has not run out is still running"):
    for
      id <- runningWithLease(left = 10.seconds)
      shown <- speedTests(reads(counted)).use(_.get(id))
    yield assertEquals(shown.map(test => (test.status, test.failure)), Some((Running, None)))

  test("a speed test that takes longer than the lease stays running, because its instance keeps renewing it"):
    for
      letGo <- Deferred[IO, Unit]
      shown <- speedTests(readsOnceLetGo(letGo), queue(heartbeat = 100.millis)).use: tests =>
        started(tests).flatMap(id => expireLease(id) *> eventuallySeen(isExpired(id))(!_) *> tests.get(id))
    yield assertEquals(shown.map(_.status), Some(Running))

  test("the speed test of an instance that stopped is cancelled and reads as failed: instance lost"):
    for
      letGo <- Deferred[IO, Unit]
      id <- speedTests(readsOnceLetGo(letGo)).use(started(_))
      _ <- expireLease(id)
      shown <- speedTests(reads(counted)).use(ended(_, id))
    yield assertEquals((shown.status, shown.failure), (Failed, Some(InstanceLost)))

  test("an id that no speed test has is no speed test"):
    assertIO(speedTests(reads(counted)).use(_.get(UUID.randomUUID)), None)

  test("the list holds the speed tests of every instance, newest first, and a lost one as failed"):
    speedTests(reads(counted)).use: tests =>
      for
        lost <- runningWithLease(left = -(10.seconds))
        done <- started(tests)
        _ <- ended(tests, done)
        listed <- tests.list.map(_.speedTests)
      yield
        assertEquals(listed.map(_.id).filter(Set(lost, done)), List(done, lost))
        assertEquals(listed.find(_.id == lost).flatMap(_.failure), Some(InstanceLost))

  test("the list holds no more than the latest hundred speed tests"):
    val many = List.fill(101)(runningWithLease(left = 30.seconds)).sequence_

    assertIO(many *> speedTests(reads(counted)).use(_.list).map(_.speedTests.size), 100)
