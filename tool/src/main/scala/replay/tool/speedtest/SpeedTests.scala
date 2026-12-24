package replay.tool.speedtest

import cats.effect.std.{Semaphore, Supervisor}
import cats.effect.{IO, Resource}
import doobie.Transactor
import doobie.implicits.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.Hour
import replay.recording.Export
import replay.tool.settings.{QueueSettings, SpeedTestSettings, WarehouseSettings}

import java.util.UUID

/** Starting, listing and reading speed tests. A test runs in the background of the instance that started it, one at a
  * time per instance, and is cancelled when the instance stops.
  */
final class SpeedTests private (
    transactor: Transactor[IO],
    instance: UUID,
    queue: QueueSettings,
    read: SpeedTests.Read,
    oneAtATime: Semaphore[IO],
    supervisor: Supervisor[IO]
):

  private val logger = Slf4jLogger.getLogger[IO]

  def start(request: StartSpeedTest): IO[Either[SpeedTests.AlreadyRunning.type, SpeedTestStarted]] =
    IO.uncancelable: _ =>
      oneAtATime.tryAcquire.flatMap:
        case false => IO.pure(Left(SpeedTests.AlreadyRunning))
        case true =>
          IO.randomUUID
            .flatTap(id => SpeedTestTable.insert(id, request, instance).transact(transactor))
            .flatTap(id => supervisor.supervise(run(id, request).guarantee(oneAtATime.release)))
            .onError(_ => oneAtATime.release)
            .map(id => Right(SpeedTestStarted(id)))

  /** The latest speed tests of every instance, newest first. */
  def list: IO[SpeedTestList] = SpeedTestTable.newest(queue.lease).transact(transactor).map(SpeedTestList.apply)

  def get(id: UUID): IO[Option[SpeedTest]] = SpeedTestTable.find(id, queue.lease).transact(transactor)

  private def run(id: UUID, request: StartSpeedTest): IO[Unit] =
    renewing(id).background
      .surround(read(request.source, request.hour))
      .handleErrorWith: thrown =>
        logger
          .error(s"speed test $id broke down: ${thrown.getClass.getName}")
          .as(Measurement(Nil, Left(SpeedTestFailure.InternalError)))
      .flatMap(measured => SpeedTestTable.finish(id, measured).transact(transactor).void)
      .handleErrorWith: thrown =>
        logger.error(s"speed test $id ended without a result: ${thrown.getClass.getName}")

  // A renewal that fails is made up for by the next: the lease outlasts two missed heartbeats.
  private def renewing(id: UUID): IO[Nothing] =
    (IO.sleep(queue.heartbeat) *> SpeedTestTable.renew(id).transact(transactor).attempt).foreverM

object SpeedTests:

  /** Reads one hour from one source, counts its runs and drops them. */
  type Read = (SpeedTestSource, Hour) => IO[Measurement]

  /** What `start` answers while this instance is running a speed test. */
  case object AlreadyRunning

  def reading(warehouse: WarehouseSettings, exported: Export, settings: SpeedTestSettings): Read =
    case (SpeedTestSource.Warehouse, hour) => WarehouseRead.measure(warehouse)(hour)
    case (SpeedTestSource.S3, hour) => S3Read.measure(exported, settings)(hour)

  /** @param instance the id of this instance, which holds the tests it starts */
  def resource(
      transactor: Transactor[IO],
      instance: UUID,
      queue: QueueSettings,
      read: Read
  ): Resource[IO, SpeedTests] =
    for
      supervisor <- Supervisor[IO](await = false)
      oneAtATime <- Resource.eval(Semaphore[IO](1))
    yield new SpeedTests(transactor, instance, queue, read, oneAtATime, supervisor)
