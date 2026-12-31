package replay.tool.coverage

import cats.effect.IO
import org.jacoco.core.analysis.{Analyzer, CoverageBuilder, IClassCoverage, ICounter, IMethodCoverage}
import org.jacoco.core.data.ExecutionDataStore
import replay.tool.images.ImageFolder
import replay.tool.report.{CoverageFile, Gap, GapKind, LineCounts, LineRange}

import java.nio.file.Path
import java.util.zip.ZipFile
import scala.jdk.CollectionConverters.*
import scala.util.Using

private[coverage] object Analysis:

  /** Holds the measured classes of the image's jars against what the replay ran. A test jar is never read. Of a class
    * that several jars hold the first in class-path order counts, because that is the one the class loader takes. The
    * methods of `GeneratedMethods` do not count towards a line.
    */
  def analyse(
      image: ImageFolder,
      classes: MeasuredClasses,
      executed: ExecutionDataStore
  ): IO[AnalysedCode] = IO.blocking:
    val builder = CoverageBuilder()
    val analyzer = Analyzer(executed, builder)
    val compiled = image.manifest.classPath
      .filterNot(image.manifest.testJars.contains)
      .foldLeft(List.empty[CompiledClass]): (analysed, jar) =>
        val names = analysed.map(_.name).toSet
        analysed ++ analyseJar(image.jars.resolve(jar), name => classes.holds(name) && !names(name), analyzer)
    val measured = builder.getClasses.asScala.toList
    AnalysedCode(measured.size, files(measured, GeneratedMethods.of(compiled)))

  /** @return the classes it analysed */
  private def analyseJar(jar: Path, wanted: String => Boolean, analyzer: Analyzer): List[CompiledClass] =
    Using.resource(ZipFile(jar.toFile)): zip =>
      zip.entries.asScala
        .filter(entry => entry.getName.endsWith(".class") && wanted(entry.getName.stripSuffix(".class")))
        .map: entry =>
          val classFile = Using.resource(zip.getInputStream(entry))(_.readAllBytes)
          analyzer.analyzeClass(classFile, entry.getName)
          CompiledClass.read(classFile)
        .toList

  /** The files the classes were compiled from. A class that does not name its file is in none. */
  private def files(classes: List[IClassCoverage], leftOut: Set[GeneratedMethods.Id]): List[CoverageFile] =
    val byPath = classes
      .filter(_.getSourceFileName != null)
      .groupBy(measured => List(measured.getPackageName, measured.getSourceFileName).filter(_.nonEmpty).mkString("/"))
    byPath.toList
      .map: (path, ofFile) =>
        val methods =
          for
            measured <- ofFile
            method <- measured.getMethods.asScala
            if !leftOut(GeneratedMethods.Id(measured.getName, method.getName, method.getDesc))
          yield method
        file(path, methods)
      .sortBy(_.path)

  private def file(path: String, methods: List[IMethodCoverage]): CoverageFile =
    // The statuses are bits: a line that ran in one method and not in another is both, which is partly covered.
    val statuses = methods
      .flatMap(method =>
        (method.getFirstLine to method.getLastLine).map(line => line -> method.getLine(line).getStatus)
      )
      .groupMapReduce(_._1)(_._2)(_ | _)
    val code = statuses.toList.sortBy(_._1).flatMap((line, status) => notFullyRun.lift(status).map(line -> _))
    val ranges = runs(code)
    CoverageFile(
      path = path,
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
