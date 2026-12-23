package replay.tool.coverage

import cats.effect.IO
import org.jacoco.core.analysis.{Analyzer, CoverageBuilder, ICounter, ISourceFileCoverage}
import org.jacoco.core.data.ExecutionDataStore
import replay.domain.ImageManifest
import replay.tool.report.{CoverageFile, Gap, GapKind, LineCounts, LineRange}

import java.nio.file.Path
import java.util.zip.ZipFile
import scala.jdk.CollectionConverters.*
import scala.util.Using

private[coverage] object Analysis:

  /** Holds the measured classes of the image's jars against what the replay ran. A test jar is never read. */
  def analyse(
      imageFolder: Path,
      manifest: ImageManifest,
      classes: MeasuredClasses,
      executed: ExecutionDataStore
  ): IO[AnalysedCode] = IO.blocking:
    val builder = CoverageBuilder()
    val analyzer = Analyzer(executed, builder)
    val jars = imageFolder.resolve(ImageManifest.jarsFolder)
    manifest.classPath.diff(manifest.testJars).foreach(jar => analyseJar(jars.resolve(jar), classes, analyzer))
    AnalysedCode(builder.getClasses.size, builder.getSourceFiles.asScala.toList.map(file).sortBy(_.path))

  private def analyseJar(jar: Path, classes: MeasuredClasses, analyzer: Analyzer): Unit =
    Using.resource(ZipFile(jar.toFile)): zip =>
      zip.entries.asScala
        .filter(entry => entry.getName.endsWith(".class") && classes.holds(entry.getName.stripSuffix(".class")))
        .foreach(entry => Using.resource(zip.getInputStream(entry))(analyzer.analyzeClass(_, entry.getName)))

  private def file(source: ISourceFileCoverage): CoverageFile =
    val code = (source.getFirstLine to source.getLastLine).toList.flatMap: line =>
      notFullyRun.lift(source.getLine(line).getStatus).map(line -> _)
    val ranges = runs(code)
    CoverageFile(
      path = List(source.getPackageName, source.getName).filter(_.nonEmpty).mkString("/"),
      lines = LineCounts(
        covered = code.count(_._2.isEmpty),
        partlyCovered = code.count(_._2.contains(GapKind.PartlyCovered)),
        missed = code.count(_._2.contains(GapKind.Missed))
      ),
      gaps = ranges.collect { case (lines, Some(kind)) => Gap(lines, kind) },
      coveredLines = ranges.collect { case (lines, None) => lines },
      sourceSkipped = None
    )

  /** For a line of code, in which way it did not fully run, if any. A line that holds no code has no entry. */
  private val notFullyRun: PartialFunction[Int, Option[GapKind]] =
    case ICounter.FULLY_COVERED => None
    case ICounter.PARTLY_COVERED => Some(GapKind.PartlyCovered)
    case ICounter.NOT_COVERED => Some(GapKind.Missed)

  /** Lines next to each other that ran in the same way, as one range. A line without code between two ends a range. */
  private def runs[A](lines: List[(Int, A)]): List[(LineRange, A)] =
    lines.foldRight(List.empty[(LineRange, A)]):
      case ((line, how), (LineRange(first, last), sameHow) :: later) if how == sameHow && first == line + 1 =>
        (LineRange(line, last), how) :: later
      case ((line, how), later) => (LineRange(line, line), how) :: later
