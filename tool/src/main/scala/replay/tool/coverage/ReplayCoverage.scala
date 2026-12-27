package replay.tool.coverage

import cats.data.EitherT
import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import fs2.Stream
import replay.domain.CoverageScope
import replay.tool.images.{ImageFolder, ImagePin}
import replay.tool.queue.HourStatus
import replay.tool.replays.ReplaySubject
import replay.tool.report.{Coverage, CoverageOutcome, LineCounts, SkippedSources, SourceSkip}
import replay.tool.vocabulary.ReportWarning

import java.util.UUID

/** The coverage of a replay that was started with coverage on and whose hours have ended.
  *
  * @param subject
  *   what the replay of an id replays
  * @param image
  *   an image's folder, held in the image cache while in use
  */
final class ReplayCoverage(
    transactor: Transactor[IO],
    subject: UUID => IO[ReplaySubject],
    descriptions: Descriptions,
    sources: Sources,
    image: ImagePin => Resource[IO, ImageFolder]
):

  /** @return
    *   `Measured` when every hour finished with execution data; otherwise `NotMeasured` and the one warning that says
    *   why. It fails when the image cannot be had or the data cannot be read, and the report says so in its own words
    */
  def measure(replay: UUID): IO[CoverageOutcome] =
    measured(replay).value.map:
      case Right(coverage) => CoverageOutcome(coverage, Nil)
      case Left(warning) => CoverageOutcome(Coverage.NotMeasured, List(warning))

  private def measured(replay: UUID): EitherT[IO, ReportWarning, Coverage] =
    for
      subject <- EitherT.liftF(subject(replay))
      description <- EitherT(descriptions.of(subject.image, subject.handler))
      // Asked before the hours: without a usable scope there was no agent, and that is the reason to give.
      _ <- EitherT.cond[IO](description.coverage.isUsable, (), ReportWarning.CoverageScopeUnusable)
      _ <- EitherT(hourWithoutData(replay).transact(transactor).map(_.toLeft(())))
      analysed <- EitherT(image(subject.image).use(analysed(replay, subject, description.coverage, _)))
    yield analysed

  private def analysed(
      replay: UUID,
      subject: ReplaySubject,
      scope: CoverageScope,
      image: ImageFolder
  ): IO[Either[ReportWarning, Coverage]] =
    for
      adapter <- IO.fromOption(image.manifest.handlers.find(_.name == subject.handler))(
        java.util.NoSuchElementException("handler")
      )
      coverage <- MeasuredClasses
        .of(scope, adapter.adapter)
        .traverse: classes =>
          for
            executed <- ExecutionMerge.union(executionData(replay))
            code <- Analysis.analyse(image, classes, executed)
            skipped <- sources.keep(subject.image.digest, image, code.files.map(_.path))
          yield coverageOf(code, skipped)
    yield coverage

  private def coverageOf(code: AnalysedCode, skipped: Map[String, SourceSkip]): Coverage =
    val files = code.files.map(file => file.copy(sourceSkipped = skipped.get(file.path)))
    val lines = files.map(_.lines)
    Coverage.Measured(
      lines = LineCounts(lines.map(_.covered).sum, lines.map(_.partlyCovered).sum, lines.map(_.missed).sum),
      classes = code.classes,
      files = files,
      skippedSources = SourceSkip.values.toList.mapFilter: reason =>
        Some(skipped.values.count(_ == reason)).filter(_ > 0).map(SkippedSources(reason, _))
    )

  /** Why the first hour that ended without execution data has none, when there is such an hour. */
  private def hourWithoutData(replay: UUID): ConnectionIO[Option[ReportWarning]] =
    sql"""SELECT coverage_failure FROM replay_hour
          WHERE replay_id = $replay AND NOT (status = ${HourStatus.Finished} AND coverage IS NOT NULL)
          ORDER BY hour LIMIT 1"""
      .query[Option[ReportWarning]]
      .map(_.getOrElse(ReportWarning.HourWithoutCoverage))
      .option

  /** One hour in memory at a time. */
  private def executionData(replay: UUID): Stream[IO, Array[Byte]] =
    sql"SELECT coverage FROM replay_hour WHERE replay_id = $replay AND coverage IS NOT NULL ORDER BY hour"
      .query[Array[Byte]]
      .streamWithChunkSize(1)
      .transact(transactor)
