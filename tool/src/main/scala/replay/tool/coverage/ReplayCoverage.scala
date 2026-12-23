package replay.tool.coverage

import cats.data.EitherT
import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import fs2.Stream
import io.circe.parser.decode
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.{CoverageScope, ImageManifest}
import replay.tool.images.ImagePin
import replay.tool.queue.HourStatus
import replay.tool.report.{Coverage, LineCounts, ReportWarning, SkippedSources, SourceSkip}

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.UUID

/** The coverage of a replay whose hours have ended.
  *
  * @param unpacked
  *   the folder of an image, held in the image cache while in use
  */
final class ReplayCoverage(
    transactor: Transactor[IO],
    descriptions: Descriptions,
    unpacked: ImagePin => Resource[IO, Path]
):

  private val logger = Slf4jLogger.getLogger[IO]
  private val sources = Sources(transactor)

  /** Never fails: a failure in coverage does not fail a replay.
    *
    * @return
    *   `Off` for a replay started without coverage; `Measured` when every hour finished with execution data and it
    *   could be analysed; otherwise `NotMeasured` and the one warning that says why. No warning in the other cases
    */
  def measure(replay: UUID): IO[(Coverage, List[ReportWarning])] =
    measured(replay).value
      .handleErrorWith: error =>
        logger
          .warn(s"coverage analysis failed: ${error.getClass.getName}")
          .as(Left(ReportWarning.CoverageAnalysisFailed))
      .map:
        case Right(coverage) => (coverage, Nil)
        case Left(warning) => (Coverage.NotMeasured, List(warning))

  private def measured(replay: UUID): EitherT[IO, ReportWarning, Coverage] =
    EitherT
      .liftF(subject(replay).transact(transactor))
      .flatMap: (coverage, pin, handler) =>
        if !coverage then EitherT.pure(Coverage.Off)
        else
          for
            description <- EitherT(descriptions.of(pin, handler))
            // Asked before the hours: without a usable scope there was no agent, and that is the reason to give.
            _ <- EitherT.cond[IO](description.coverage.isUsable, (), ReportWarning.CoverageScopeUnusable)
            hours <- EitherT.liftF(hours(replay).transact(transactor))
            _ <- EitherT.fromEither[IO](hours.traverse_(_.recorded))
            analysed <- EitherT(unpacked(pin).use(analysed(replay, pin.digest, handler, description.coverage, _)))
          yield analysed

  private def analysed(
      replay: UUID,
      imageDigest: String,
      handler: String,
      scope: CoverageScope,
      imageFolder: Path
  ): IO[Either[ReportWarning, Coverage]] =
    for
      manifest <- manifest(imageFolder)
      adapter <- IO.fromOption(manifest.handlers.find(_.name == handler))(java.util.NoSuchElementException("handler"))
      coverage <- MeasuredClasses
        .of(scope, adapter.adapter)
        .traverse: classes =>
          for
            executed <- ExecutionMerge.union(executionData(replay))
            code <- Analysis.analyse(imageFolder, manifest, classes, executed)
            skipped <- sources.keep(imageDigest, imageFolder, manifest.sourceRoots, code.files.map(_.path))
          yield coverageOf(code, skipped)
    yield coverage

  private def manifest(imageFolder: Path): IO[ImageManifest] =
    IO.blocking(String(Files.readAllBytes(imageFolder.resolve(ImageManifest.fileName)), UTF_8))
      .flatMap(text => IO.fromEither(decode[ImageManifest](text)))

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

  private def subject(replay: UUID): ConnectionIO[(Boolean, ImagePin, String)] =
    sql"SELECT coverage, image_commit, image_digest, handler FROM replay WHERE id = $replay"
      .query[(Boolean, String, String, String)]
      .map((coverage, commit, digest, handler) => (coverage, ImagePin(commit, digest), handler))
      .unique

  private def hours(replay: UUID): ConnectionIO[List[HourCoverage]] =
    sql"""SELECT status = ${HourStatus.Finished.word} AND coverage IS NOT NULL, coverage_failure
          FROM replay_hour WHERE replay_id = $replay ORDER BY hour"""
      .query[(Boolean, Option[String])]
      .map(HourCoverage.apply)
      .to[List]

  /** One hour in memory at a time. */
  private def executionData(replay: UUID): Stream[IO, Array[Byte]] =
    sql"SELECT coverage FROM replay_hour WHERE replay_id = $replay AND coverage IS NOT NULL ORDER BY hour"
      .query[Array[Byte]]
      .streamWithChunkSize(1)
      .transact(transactor)
