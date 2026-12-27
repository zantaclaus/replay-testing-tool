package replay.tool.coverage

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import io.circe.syntax.*
import replay.protocol.{AdapterFault, DescribeFailure, Described}
import replay.tool.Eventually.eventuallySeen
import replay.tool.{CapturedLogs, TestSettings}
import replay.tool.database.PostgresSuite
import replay.tool.vocabulary.ReportWarning

import java.io.IOException
import java.nio.file.Path
import scala.concurrent.duration.{DurationInt, FiniteDuration}

class DescriptionsSpec extends PostgresSuite:

  private val engine = ResourceSuiteLocalFixture("engine", FakeEngine.classPath)

  override def munitFixtures = super.munitFixtures :+ engine

  private val description = CoverageFixtures.description("price-order", PricingImage.scope)

  private def settings = TestSettings.replay.copy(engineClassPath = engine(), describeDeadline = 30.seconds)

  /** macOS gives this one to every process it starts. */
  private val givenByTheSystem = Set("__CF_USER_TEXT_ENCODING")

  private def descriptions(imageFolder: Path, describeDeadline: FiniteDuration = 30.seconds) =
    Descriptions(transactor, settings.copy(describeDeadline = describeDeadline), _ => Resource.pure(imageFolder))

  private def withoutImage =
    Descriptions(
      transactor,
      settings,
      _ => Resource.eval(IO.raiseError[Path](IOException("registry down")))
    )

  private def alive(process: Long): IO[Boolean] =
    IO(ProcessHandle.of(process).map(_.isAlive).orElse(false))

  test("a description is read from the image by a describe JVM"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          described <- descriptions(folder).of(pin, "price-order")
        yield assertEquals(described, Right(description))

  test("the describe JVM, which runs the adapter's code, gets none of the tool's environment"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          _ <- descriptions(folder).of(pin, "price-order")
          seen <- FakeEngine.environment(folder)
        yield
          assert(sys.env.nonEmpty)
          assertEquals(seen.intersect(sys.env.keySet) -- givenByTheSystem, Set.empty[String])

  test("the second time, the description comes from the table and no describe JVM runs"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          first <- descriptions(folder).of(pin, "price-order")
          second <- descriptions(folder).of(pin, "price-order")
          runs <- FakeEngine.runs(folder)
        yield
          assertEquals(second, first)
          assertEquals(runs.size, 1)

  test("each handler of an image is described on its own"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          _ <- descriptions(folder).of(pin, "price-order")
          _ <- descriptions(folder).of(pin, "refund-order")
          runs <- FakeEngine.runs(folder)
        yield assertEquals(runs.size, 2)

  test("a describe JVM that hangs is killed at the deadline, and the description is 'describe failed'"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          described <- descriptions(folder, describeDeadline = 5.seconds).of(pin, "hangs")
          runs <- FakeEngine.runs(folder)
          _ <- eventuallySeen(runs.forallM(alive(_).map(!_)))(identity)
        yield
          assertEquals(described, Left(ReportWarning.DescribeFailed))
          assertEquals(runs.size, 1)

  test("a describe JVM that exits with an error is 'describe failed', and is asked again the next time"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          first <- descriptions(folder).of(pin, "crashes")
          second <- descriptions(folder).of(pin, "crashes")
          runs <- FakeEngine.runs(folder)
        yield
          assertEquals(List(first, second), List.fill(2)(Left(ReportWarning.DescribeFailed)))
          assertEquals(runs.size, 2)

  test("of an adapter with a fault, the log says the fault, the adapter's class and the class it threw"):
    val threw = DescribeFailure(AdapterFault.AdapterThrew, Some("com.example.Replay"), Some("java.lang.LinkageError"))
    val answer = Described(adapterApi = 1, handlers = Nil, failures = List(threw)).asJson.noSpaces

    FakeEngine
      .imageDescribedAs(answer)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          captured <- CapturedLogs.during(descriptions(folder).of(pin, "price-order"))
        yield
          assertEquals(captured.result, Left(ReportWarning.DescribeFailed))
          assert(
            captured.logs.contains("describe failed: adapter threw: com.example.Replay (java.lang.LinkageError)"),
            captured.logs
          )

  test("a describe JVM that describes another handler than the one asked for is 'describe failed'"):
    FakeEngine
      .imageDescribedAs(description)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          described <- descriptions(folder).of(pin, "refund-order")
        yield assertEquals(described, Left(ReportWarning.DescribeFailed))

  test("a describe JVM that writes something else than a description is 'describe failed'"):
    FakeEngine
      .imageDescribedAs("""{"handler": 7}""")
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          described <- descriptions(folder).of(pin, "price-order")
        yield assertEquals(described, Left(ReportWarning.DescribeFailed))

  test("a description larger than any adapter has use for is 'describe failed', though it would read as one"):
    val padded = FakeEngine.answerOf(description) + " " * DescribeJvm.MaxOutputBytes

    FakeEngine
      .imageDescribedAs(padded)
      .use: folder =>
        for
          pin <- CoverageFixtures.newPin
          described <- descriptions(folder).of(pin, "price-order")
        yield assertEquals(described, Left(ReportWarning.DescribeFailed))

  test("an image that cannot be had fails, which is not 'describe failed'"):
    CoverageFixtures.newPin.flatMap(withoutImage.of(_, "price-order")).intercept[IOException]

  test("a kept description is given without the image"):
    for
      pin <- CoverageFixtures.newPin
      _ <- FakeEngine.imageDescribedAs(description).use(descriptions(_).of(pin, "price-order"))
      described <- withoutImage.of(pin, "price-order")
    yield assertEquals(described, Right(description))
