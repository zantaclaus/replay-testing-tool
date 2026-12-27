package replay.tool

import cats.effect.{ExitCode, IO, IOApp, Resource}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.protocol.Protocol
import replay.recording.Export
import replay.tool.api.{Api, HttpApi}
import replay.tool.coverage.{Descriptions, ReplayCoverage, Sources}
import replay.tool.database.Database
import replay.tool.health.{Bucket, Health, Startup}
import replay.tool.images.{ImageCache, ImagePull, Images, Registry}
import replay.tool.queue.{Heartbeat, HourQueue, Reaper}
import replay.tool.replays.{ImageProblem, Replays}
import replay.tool.report.{Cleanup, Finalize}
import replay.tool.settings.{ByteSize, Settings}
import replay.tool.speedtest.SpeedTests
import replay.tool.worker.{Pulse, ReplayBinding, Worker}

/** The tool as a process: one instance of the service. It is set only from the environment. */
object Main extends IOApp:

  private val WrongSettings = ExitCode(2)
  private val logger = Slf4jLogger.getLogger[IO]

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
      pulse <- Resource.eval(Pulse.create)
      transactor <- Database.transactor(settings.database)
      registry <- Registry.client(settings.registry).map(Registry(_, settings.registry))
      images <- Resource.eval(Images(registry))
      imageCache <- Resource.eval(
        ImageCache.open(settings.imageCache, ImagePull(registry, settings.imageCache.size).into)
      )
      bucket <- Bucket.client(settings.bucket)
      exported = Export(bucket, settings.bucket.name, settings.bucket.prefix)
      speedTests <- SpeedTests.resource(
        transactor,
        settings.queue,
        SpeedTests.reading(settings.warehouse, exported, settings.speedTest)
      )
      sources = Sources(transactor)
      replays = Replays(
        transactor,
        ImageProblem.resolving(images.image),
        settings.replay.lanes,
        supportedAdapterApi = Protocol.AdapterApiVersion
      )
      health = Health(
        transactor,
        registry = registry.ping,
        bucket = Bucket.probe(bucket, settings.bucket.name)
      )
      api = Api(
        startReplay = replays.start,
        replays = replays.list,
        replay = replays.find,
        replayExists = replays.exists,
        timings = replays.timings,
        source = sources.read,
        stopReplay = replays.stop,
        images = ImageProblem.answering(images.list),
        latestImage = ImageProblem.answering(images.latest),
        image = ImageProblem.resolving(images.image),
        startSpeedTest = speedTests.start,
        speedTests = speedTests.list,
        speedTest = speedTests.get,
        serviceReadiness = health.serviceReadiness,
        started = startup.started,
        ready = health.ready,
        alive = pulse.isBeating
      )
      _ <- HttpApi.server(settings.httpPort, HttpApi.app(api, settings.webDir))
      _ <- Resource.eval(startup.after(Database.migrate(settings.database)))
      descriptions = Descriptions(transactor, settings.replay, imageCache.folder(_).map(_.path))
      coverage = ReplayCoverage(transactor, replays.subject, descriptions, sources, imageCache.folder)
      finalize = Finalize(
        transactor,
        id,
        settings.queue,
        settings.examplesPerGroup,
        descriptions.kept,
        coverage.measure
      )
      cleanup = Cleanup(transactor, settings.keepReplays)
      heartbeat <- Heartbeat.resource(settings.database, settings.queue, id, settings.replay.hoursInFlight)
      worker <- Resource.eval(
        Worker.create(
          HourQueue(transactor, id, settings.queue),
          heartbeat,
          Reaper(transactor, settings.queue),
          finalize.finalizeOne.ifM(IO.pure(true), cleanup.deleteOne),
          ReplayBinding(replays.subject, imageCache, descriptions, settings.replay, settings.bucket).of,
          settings.replay,
          settings.queue,
          pulse
        )
      )
      _ <- Worker.resource(worker)
      _ <- Resource.eval(
        logger.info(
          s"instance $id, built from ${settings.buildCommit}, is working, and answers on port ${settings.httpPort}"
        )
      )
    yield ()
