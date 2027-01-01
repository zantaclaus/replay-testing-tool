package replay.tool.coverage

import cats.effect.{IO, Resource}
import fs2.io.file.Files as TemporaryFiles
import replay.domain.Fixtures.commit
import replay.domain.{CoverageScope, ImageManifest}
import replay.tool.images.ImageFolder

import java.io.File
import java.nio.file.{Files, Path}
import java.time.Instant
import scala.jdk.CollectionConverters.*

/** An unpacked image whose code under test is Scala 2.13, as a handler's is: the classes of the build's
  * `coverage-fixture`. The tests are Scala 3, whose compiler writes other class files.
  */
object ParcelImage:

  val measured: MeasuredClasses = MeasuredClasses
    .of(CoverageScope(includes = List("com.example.parcel.*"), excludes = Nil), "com.example.parcel.ParcelReplay")
    .fold(warning => throw IllegalStateException(warning.word), identity)

  private val classPath = sys.props("replay.coverageFixture").split(File.pathSeparator).toList.map(Path.of(_))
  private val sources = Path.of(sys.props("replay.coverageFixtureSources"))

  /** The class files, as the build compiled them. */
  val classes: Path = classPath.head

  val unpacked: Resource[IO, ImageFolder] =
    TemporaryFiles[IO].tempDirectory.map(_.toNioPath).evalMap(folder => IO.blocking(build(folder)))

  /** The execution data of an hour that ran `Shipping.ship` once. */
  def hour: Array[Byte] =
    InstrumentedRun.executionData(classes, classPath.tail): loader =>
      val _ = loader.loadClass("com.example.parcel.Shipping").getMethod("ship").invoke(null)

  /** The lines of a file such as `Parcel.scala`, by their number. */
  def linesOf(name: String): Map[Int, String] =
    Files
      .readAllLines(sources.resolve("com/example/parcel").resolve(name))
      .asScala
      .zipWithIndex
      .map((text, index) => index + 1 -> text.trim)
      .toMap

  private def build(folder: Path): ImageFolder =
    val jars = Files.createDirectories(folder.resolve(ImageManifest.jarsFolder))
    JavaCode.jar(jars.resolve("parcel.jar"), classes)(_.endsWith(".class"))
    val manifest = ImageManifest(
      commit = commit("3f2a9c1d"),
      builtAt = Instant.parse("2026-12-08T03:00:00Z"),
      adapterApi = 1,
      handlers = Nil,
      classPath = List("parcel.jar"),
      testJars = Nil,
      sourceRoots = Nil
    )
    ImageFolder(folder, manifest)
