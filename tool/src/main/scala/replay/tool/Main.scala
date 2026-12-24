package replay.tool

import cats.effect.{ExitCode, IO, IOApp, Resource}
import cats.syntax.all.*
import replay.protocol.Protocol
import replay.recording.Export
import replay.tool.api.{Api, HttpApi}
import replay.tool.coverage.{Descriptions, ReplayCoverage, Sources}
import replay.tool.database.Database
import replay.tool.health.{Bucket, Health, Startup}
import replay.tool.images.{ImageCache, ImagePull, Images, Registry}
import replay.tool.queue.{Heartbeat, HourQueue, Reaper}
import replay.tool.replays.{ImageProblem, Replays}
import replay.tool.report.{CoverageOutcome, Finalize}
import replay.tool.settings.{ByteSize, Settings}
import replay.tool.speedtest.SpeedTests
import replay.tool.worker.{ReplayBinding, Worker}

/** The tool as a process: one instance of the service. It is set only from the environment. */
object Main extends IOApp:

  private val WrongSettings = ExitCode(2)

  def run(args: List[String]): IO[ExitCode] =
    Settings.load(sys.env, ByteSize.bytes(Runtime.getRuntime.maxMemory)) match
      case Left(errors) => errors.traverse_(error => IO.consoleForIO.errorln(error.message)).as(WrongSettings)
      case Right(settings) => instance(settings).useForever

  /** Everything one instance runs. What is acquired last is released first, so on SIGTERM the instance stops claiming,
    * gives its hours back, stops its replay JVM and leaves the instance registry while the server and the pools are
    * still there, and closes those last.
    */
  private def instance(settings: Settings): Resource[IO, Unit] =
    for
      id <- Resource.eval(IO.randomUUID)
      startup <- Resource.eval(Startup.create)
      transactor <- Database.transactor(settings.database)
      registry <- Registry.client(settings.registry).map(Registry(_, settings.registry))
      images <- Resource.eval(Images(registry))
      imageCache <- Resource.eval(ImageCache.open(settings.imageCache, ImagePull(registry).into))
      bucket <- Bucket.client(settings.bucket)
      exported = Export(bucket, settings.bucket.bucket, settings.bucket.prefix)
      speedTests <- SpeedTests.resource(
        transactor,
        id,
        settings.queue,
        SpeedTests.reading(settings.warehouse, exported, settings.speedTest)
      )
      descriptions = Descriptions(transactor, settings.replay, imageCache.folder)
      coverage = ReplayCoverage(transactor, descriptions, imageCache.folder)
      sources = Sources(transactor)
      replays = Replays(
        transactor,
        ImageProblem.resolving(images.image),
        settings.replay.lanes,
        supportedAdapterApi = Protocol.AdapterApiVersion
      )
      health = Health(
        transactor,
        settings.queue,
        registry = registry.ping.timeout(Health.ProbeTimeout),
        bucket = Bucket.probe(bucket, settings.bucket.bucket)
      )
      api = Api(
        startReplay = replays.start,
        replays = replays.list,
        replay = replays.find,
        replayExists = replays.exists,
        timings = replays.timings,
        source = sources.read,
        stopReplay = replays.stop,
        images = images.list.map(_.leftMap(ImageProblem.of)),
        latestImage = images.latest.map(_.leftMap(ImageProblem.of)),
        image = ImageProblem.resolving(images.image),
        startSpeedTest = speedTests.start,
        speedTests = speedTests.list,
        speedTest = speedTests.get,
        serviceReadiness = health.serviceReadiness,
        started = startup.started,
        ready = health.ready
      )
      _ <- HttpApi.server(settings.httpPort, HttpApi.app(api, settings.webDir))
      _ <- Resource.eval(startup.after(Database.migrate(settings.database)))
      finalize = Finalize(
        transactor,
        id,
        settings.queue,
        settings.signOff,
        settings.examplesPerGroup,
        descriptions.kept,
        replay => coverage.measure(replay).map(CoverageOutcome(_, _))
      )
      heartbeat <- Heartbeat.resource(settings.database, settings.queue, id, settings.replay.hoursInFlight)
      worker <- Resource.eval(
        Worker.create(
          HourQueue(transactor, id, settings.queue),
          heartbeat,
          Reaper(transactor, settings.queue),
          finalize.finalizeOne,
          ReplayBinding(transactor, imageCache, descriptions, settings.replay, settings.bucket).of,
          settings.replay,
          settings.queue
        )
      )
      _ <- Worker.resource(worker)
    yield ()
