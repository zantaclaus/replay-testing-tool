package replay.tool.worker

import cats.data.EitherT
import cats.effect.{IO, Resource}
import doobie.Transactor
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.coverage.{Descriptions, MeasuredClasses}
import replay.tool.images.{ImageCache, ImageFailure, ImageFolder, ImagePin}
import replay.tool.queue.HourCoverage
import replay.tool.report.ReportWarning
import replay.tool.settings.{BucketSettings, ReplaySettings}
import replay.tool.supervisor.{BoundReplay, ReplayJvm}
import replay.tool.worker.ReplayBinding.Timed

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** Binds an instance to a replay: its image out of the cache, held for as long as the replay JVM runs on it, and the
  * replay JVM itself.
  */
final class ReplayBinding(
    transactor: Transactor[IO],
    images: ImageCache,
    descriptions: Descriptions,
    settings: ReplaySettings,
    bucket: BucketSettings
):

  def of(replay: UUID): Resource[IO, Either[ImageFailure, Binding]] =
    val bound =
      for
        subject <- EitherT.liftF(Resource.eval(subject(replay)))
        image <- EitherT(timed(images.use(subject.pin)).map(found => found.value.map(Timed(_, found.took))))
        agent <- EitherT.liftF(Resource.eval(agent(subject, image.value)))
        jvm <- EitherT.liftF(timed(ReplayJvm.start(subject.on(image.value, agent.toOption), settings, bucket)))
      yield
        val withoutData = agent match
          case Left(withoutAgent) => withoutAgent
          case Right(_) if jvm.value.agentDropped => HourCoverage.NotRecorded(ReportWarning.CoverageAgentFailed)
          case Right(_) => HourCoverage.NotRecorded(ReportWarning.HourWithoutCoverage)
        Binding(jvm.value, withoutData, image.took, jvm.took)
    bound.value

  /** The option the JaCoCo agent runs with, or what the replay's hours are saved with because it does not run.
    *
    * The image is described whether coverage is on or not: the description is kept, and its rules are the rules of the
    * report.
    */
  private def agent(subject: ReplayBinding.Subject, image: ImageFolder): IO[Either[HourCoverage, String]] =
    descriptions
      .of(subject.pin, subject.handler)
      .map: described =>
        val measured =
          for
            description <- described
            adapter <- image.manifest.handlers.find(_.name == subject.handler).toRight(ReportWarning.DescribeFailed)
            classes <- MeasuredClasses.of(description.coverage, adapter.adapter)
          yield classes.agentOption
        if subject.coverage then measured.left.map(HourCoverage.NotRecorded(_)) else Left(HourCoverage.Off)

  private def subject(replay: UUID): IO[ReplayBinding.Subject] =
    sql"SELECT handler, image_commit, image_digest, lanes, coverage FROM replay WHERE id = $replay"
      .query[(String, String, String, Int, Boolean)]
      .map((handler, commit, digest, lanes, coverage) =>
        ReplayBinding.Subject(handler, ImagePin(commit, digest), lanes, coverage)
      )
      .unique
      .transact(transactor)

  private def timed[A](resource: Resource[IO, A]): Resource[IO, Timed[A]] =
    for
      before <- Resource.eval(IO.monotonic)
      acquired <- resource
      after <- Resource.eval(IO.monotonic)
    yield Timed(acquired, after - before)

object ReplayBinding:

  private final case class Timed[A](value: A, took: FiniteDuration)

  private final case class Subject(handler: String, pin: ImagePin, lanes: Int, coverage: Boolean):
    def on(image: ImageFolder, agentOption: Option[String]): BoundReplay =
      BoundReplay(image.path, handler, lanes, agentOption)
