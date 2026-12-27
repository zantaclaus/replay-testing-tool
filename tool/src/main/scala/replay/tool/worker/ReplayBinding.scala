package replay.tool.worker

import cats.data.EitherT
import cats.effect.{IO, Resource}
import replay.domain.{Description, ImageManifest}
import replay.tool.coverage.{Descriptions, MeasuredClasses}
import replay.tool.images.{ImageCache, ImageFailure}
import replay.tool.queue.HourCoverage
import replay.tool.replays.ReplaySubject
import replay.tool.settings.{BucketSettings, ReplaySettings}
import replay.tool.supervisor.{BoundReplay, ReplayJvm}
import replay.tool.vocabulary.ReportWarning
import replay.tool.worker.ReplayBinding.Timed

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** Binds an instance to a replay: its image out of the cache, held for as long as the replay JVM runs on it, and the
  * replay JVM itself.
  *
  * @param subject
  *   what the replay of an id replays
  */
final class ReplayBinding(
    subject: UUID => IO[ReplaySubject],
    images: ImageCache,
    descriptions: Descriptions,
    settings: ReplaySettings,
    bucket: BucketSettings
):

  def of(replay: UUID): Resource[IO, Either[ImageFailure, Binding]] =
    val bound =
      for
        subject <- EitherT.liftF(Resource.eval(subject(replay)))
        image <- EitherT(timed(images.use(subject.image)).map(found => found.value.map(Timed(_, found.took))))
        // The image is described whether coverage is on or not: the description is kept, and its rules are the rules
        // of the report.
        described <- EitherT.liftF(Resource.eval(descriptions.of(subject.image, subject.handler)))
        agent = ReplayBinding.agentOption(subject, image.value.manifest, described)
        onImage = BoundReplay(image.value.path, subject.handler, subject.lanes, agent.toOption)
        jvm <- EitherT.liftF(timed(ReplayJvm.start(onImage, settings, bucket)))
      yield Binding(jvm.value, ReplayBinding.withoutData(agent, jvm.value.agentDropped), image.took, jvm.took)
    bound.value

  private def timed[A](resource: Resource[IO, A]): Resource[IO, Timed[A]] =
    for
      before <- Resource.eval(IO.monotonic)
      acquired <- resource
      after <- Resource.eval(IO.monotonic)
    yield Timed(acquired, after - before)

object ReplayBinding:

  private final case class Timed[A](value: A, took: FiniteDuration)

  /** The option the JaCoCo agent runs with, or what the replay's hours are saved with because it does not run.
    *
    * @param described
    *   what the adapter said of itself, or the warning of the report when it gave no description
    */
  private[worker] def agentOption(
      subject: ReplaySubject,
      manifest: ImageManifest,
      described: Either[ReportWarning, Description]
  ): Either[HourCoverage, String] =
    if !subject.coverage then Left(HourCoverage.Off)
    else
      val measured =
        for
          description <- described
          adapter <- manifest.handlers.find(_.name == subject.handler).toRight(ReportWarning.DescribeFailed)
          classes <- MeasuredClasses.of(description.coverage, adapter.adapter)
        yield classes.agentOption
      measured.left.map(HourCoverage.NotRecorded(_))

  /** What an hour that recorded no coverage data is saved with: coverage is off, or why it is on and not recorded.
    *
    * @param agent
    *   the answer of [[agentOption]]
    * @param agentDropped
    *   the replay JVM only started without the agent it was given
    */
  private[worker] def withoutData(agent: Either[HourCoverage, String], agentDropped: Boolean): HourCoverage =
    agent match
      case Left(withoutAgent) => withoutAgent
      case Right(_) if agentDropped => HourCoverage.NotRecorded(ReportWarning.CoverageAgentFailed)
      case Right(_) => HourCoverage.NotRecorded(ReportWarning.HourWithoutCoverage)
