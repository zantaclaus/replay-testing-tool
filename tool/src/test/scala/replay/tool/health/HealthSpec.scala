package replay.tool.health

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.TestSettings
import replay.tool.database.{EmptyDatabase, ReplayRows}
import replay.tool.health.DependencyState.{Down, Ok, Slow}

import java.net.ServerSocket
import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.util.Using

class HealthSpec extends EmptyDatabase:

  private val lease = 30.seconds
  private val queue = TestSettings.queue.copy(lease = lease)
  private val failing = IO.raiseError[Unit](new IllegalStateException)

  private def health(
      database: Transactor[IO] = transactor,
      registry: IO[Unit] = IO.unit,
      bucket: IO[Unit] = IO.unit
  ): Health = Health(database, queue, registry, bucket, probeTimeout = 500.millis)

  private def unreachableDatabase: Transactor[IO] =
    val closedPort = Using.resource(new ServerSocket(0))(_.getLocalPort)
    Transactor.fromDriverManager[IO](
      driver = "org.postgresql.Driver",
      url = s"jdbc:postgresql://127.0.0.1:$closedPort/replay",
      user = "any-user",
      password = "any-password",
      logHandler = None
    )

  /** Holds a lock that the queue's count has to wait for, for as long as `test` runs. */
  private def whileDatabaseStalls[A](test: IO[A]): IO[A] =
    WeakAsync
      .liftIO[ConnectionIO]
      .use: lift =>
        (sql"LOCK TABLE instance IN ACCESS EXCLUSIVE MODE".update.run *> lift.liftIO(test)).transact(transactor)

  private def instance(hoursInFlight: Int, heartbeatAge: FiniteDuration): ConnectionIO[Int] =
    sql"""INSERT INTO instance (id, hours_in_flight, heartbeat_at)
          VALUES (${UUID.randomUUID}, $hoursInFlight, now() - ${heartbeatAge.toSeconds} * interval '1 second')""".update.run

  /** One replay with one hour per given status; running hours carry a heartbeat of the given age. */
  private def hours(statuses: (String, FiniteDuration)*): ConnectionIO[Unit] =
    ReplayRows
      .insertReplay()
      .flatMap: replay =>
        statuses.toList.zipWithIndex.traverse_ { case ((status, heartbeatAge), index) =>
          val hour = f"20261208$index%02d"
          sql"""INSERT INTO replay_hour (replay_id, hour, status, holder, heartbeat_at)
              VALUES ($replay, $hour, $status, ${UUID.randomUUID},
                      now() - ${heartbeatAge.toSeconds} * interval '1 second')""".update.run
        }

  private def queueAfter(rows: ConnectionIO[?]): IO[QueueState] =
    rows.transact(transactor) *> health().serviceReadiness.map(_.queue)

  test("every dependency whose probe succeeds in time is ok"):
    val readiness = health().serviceReadiness

    assertIO(readiness.map(found => (found.database, found.registry, found.bucket)), (Ok, Ok, Ok))

  test("a registry whose probe fails is down, and the other dependencies are still ok"):
    val readiness = health(registry = failing).serviceReadiness

    assertIO(readiness.map(found => (found.database, found.registry, found.bucket)), (Ok, Down, Ok))

  test("a bucket whose probe fails is down"):
    assertIO(health(bucket = failing).serviceReadiness.map(_.bucket), Down)

  test("a dependency whose probe has not ended within the timeout is slow"):
    assertIO(health(registry = IO.never).serviceReadiness.map(_.registry), Slow)

  test("a probe that cannot be stopped does not hold the answer back"):
    assertIO(health(bucket = IO.never.uncancelable).serviceReadiness.map(_.bucket), Slow)

  test("a database that cannot be reached is down, and the queue reads as empty"):
    val readiness = health(database = unreachableDatabase).serviceReadiness

    assertIO(readiness.map(found => (found.database, found.queue)), (Down, QueueState(0, 0, 0)))

  test("a database that does not answer within the timeout is slow"):
    assertIO(whileDatabaseStalls(health().serviceReadiness.map(_.database)), Slow)

  test("an instance is ready when its database answers"):
    assertIO(health().ready, true)

  test("an instance is not ready when its database cannot be reached"):
    assertIO(health(database = unreachableDatabase).ready, false)

  test("an instance is not ready when its database does not answer within the timeout"):
    assertIO(whileDatabaseStalls(health().ready), false)

  test("an instance is ready whatever the registry and the bucket do"):
    assertIO(health(registry = failing, bucket = IO.never).ready, true)

  test("workers are the hours in flight of every instance whose heartbeat is younger than the lease"):
    val instances = instance(hoursInFlight = 2, heartbeatAge = 1.second) *>
      instance(hoursInFlight = 3, heartbeatAge = lease - 10.seconds) *>
      instance(hoursInFlight = 4, heartbeatAge = lease + 10.seconds)

    assertIO(queueAfter(instances).map(_.workers), 5)

  test("busy are the running hours whose lease is live"):
    val running = hours("running" -> 1.second, "running" -> 5.seconds, "running" -> (lease + 10.seconds))

    assertIO(queueAfter(running).map(_.busy), 2)

  test("waiting are the queued hours, and no hour that has ended"):
    val waiting = hours(
      "queued" -> 0.seconds,
      "queued" -> 0.seconds,
      "queued" -> 0.seconds,
      "running" -> 1.second,
      "finished" -> 1.second,
      "failed" -> 1.second,
      "stopped" -> 1.second
    )

    assertIO(queueAfter(waiting).map(_.waiting), 3)

  test("the memory is that of the JVM that answers: a heap in use within its limit, and what it uses beside the heap"):
    health().serviceReadiness.map: found =>
      val memory = found.memory
      assert(memory.heapUsedBytes > 0 && memory.heapUsedBytes <= memory.heapMaxBytes, memory)
      assertEquals(memory.heapMaxBytes, Runtime.getRuntime.maxMemory)
      assert(memory.nonHeapUsedBytes > 0, memory)

  test("with no instance and no hour, the queue is empty"):
    assertIO(queueAfter(FC.unit), QueueState(workers = 0, busy = 0, waiting = 0))
