package replay.tool.coverage

import cats.effect.{IO, Resource}
import doobie.implicits.*
import fs2.io.file.Files as TemporaryFiles
import replay.domain.CoverageScope
import replay.tool.CapturedLogs
import replay.tool.coverage.CoverageFixtures.{Hour, finished}
import replay.tool.database.PostgresSuite
import replay.tool.images.ImagePin
import replay.tool.queue.HourStatus
import replay.tool.report.*

import java.io.IOException
import java.nio.file.{Files, Path}

class ReplayCoverageSpec extends PostgresSuite:

  private val image = ResourceSuiteLocalFixture("image", PricingImage.unpacked)
  private val noEngine = ResourceSuiteLocalFixture("no engine", TemporaryFiles[IO].tempDirectory.map(_.toNioPath))

  override def munitFixtures = super.munitFixtures ++ List(image, noEngine)

  private val handler = PricingImage.handler
  private val canary = "CANARY-7d1f0c93"

  private def coverageOf(imageFolder: Resource[IO, Path]): ReplayCoverage =
    val unpacked = (_: ImagePin) => imageFolder
    ReplayCoverage(transactor, Descriptions(transactor, CoverageFixtures.settings(noEngine()), unpacked), unpacked)

  private def coverage: ReplayCoverage = coverageOf(Resource.pure(image().folder))

  /** A replay of an image whose description is already kept, as it is once the replay's hours ran. */
  private def replayOf(coverage: Boolean, scope: CoverageScope = PricingImage.scope)(hours: Hour*) =
    for
      pin <- CoverageFixtures.newPin
      _ <- CoverageFixtures.storeDescription(pin, CoverageFixtures.description(handler, scope)).transact(transactor)
      replay <- CoverageFixtures.replay(pin, handler, coverage, hours*).transact(transactor)
    yield replay

  private def storedSourceWith(text: String): IO[Int] =
    sql"SELECT count(*) FROM image_source WHERE source LIKE ${s"%$text%"}".query[Int].unique.transact(transactor)

  test("a replay started without coverage is 'Coverage off', with no warning"):
    for
      replay <- replayOf(coverage = false)(Hour(HourStatus.Finished, coverage = None))
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.Off, Nil))

  test("a replay whose every hour finished with execution data is measured over the union of its hours"):
    for
      replay <- replayOf(coverage = true)(finished(image().hour(amount = 5)), finished(image().hour(amount = 500)))
      measured <- coverage.measure(replay)
    yield assertEquals(
      measured,
      (
        Coverage.Measured(
          lines = LineCounts(covered = 3, partlyCovered = 0, missed = 3),
          classes = 1,
          files = List(
            CoverageFile(
              path = PricingImage.discount,
              lines = LineCounts(covered = 3, partlyCovered = 0, missed = 3),
              gaps = List(Gap(LineRange(14, 15), GapKind.Missed), Gap(LineRange(17, 17), GapKind.Missed)),
              coveredLines = List(LineRange(7, 8), LineRange(10, 10)),
              sourceSkipped = None
            )
          ),
          skippedSources = Nil
        ),
        Nil
      )
    )

  test("the source text of a measured file is kept for the replay"):
    for
      replay <- replayOf(coverage = true)(finished(image().hour(amount = 5)))
      _ <- coverage.measure(replay)
      source <- Sources(transactor).read(replay, PricingImage.discount)
    yield assertEquals(source, Some(SourceText(PricingImage.discount, PricingImage.discountText)))

  test(
    "a file that looks like a credential is measured, counted as skipped, and its text is stored and logged nowhere"
  ):
    PricingImage.unpacked.use: withCredential =>
      for
        _ <- IO.blocking(Files.writeString(withCredential.discountSource, s"String apiKey = \"$canary\";\n"))
        replay <- replayOf(coverage = true)(finished(withCredential.hour(amount = 5)))
        measured <- CapturedLogs.during(coverageOf(Resource.pure(withCredential.folder)).measure(replay))
        stored <- storedSourceWith(canary)
      yield
        measured.result match
          case (Coverage.Measured(_, _, List(file), skippedSources), Nil) =>
            assertEquals(file.lines, LineCounts(covered = 1, partlyCovered = 1, missed = 4))
            assertEquals(file.sourceSkipped, Some(SourceSkip.LooksLikeCredential))
            assertEquals(skippedSources, List(SkippedSources(SourceSkip.LooksLikeCredential, files = 1)))
          case other => fail(s"not measured with one file: $other")
        assertEquals(stored, 0)
        assert(!measured.logs.exists(_.contains(canary)))

  test("an hour that did not finish leaves coverage not measured, with the one warning that says so"):
    for
      replay <- replayOf(coverage = true)(
        finished(image().hour(amount = 5)),
        Hour(HourStatus.Failed, coverage = None)
      )
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.NotMeasured, List(ReportWarning.HourWithoutCoverage)))

  test("an hour that finished without execution data leaves coverage not measured"):
    for
      replay <- replayOf(coverage = true)(
        finished(image().hour(amount = 5)),
        Hour(HourStatus.Finished, coverage = None)
      )
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.NotMeasured, List(ReportWarning.HourWithoutCoverage)))

  test("an hour that says why it recorded no execution data gives that warning"):
    val agentFailed = Some(ReportWarning.CoverageAgentFailed.word)

    for
      replay <- replayOf(coverage = true)(Hour(HourStatus.Finished, coverage = None, coverageFailure = agentFailed))
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.NotMeasured, List(ReportWarning.CoverageAgentFailed)))

  test("execution data that cannot be read never fails: coverage is not measured, with the one warning"):
    for
      replay <- replayOf(coverage = true)(
        finished(image().hour(amount = 5)),
        finished("not execution data".getBytes)
      )
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.NotMeasured, List(ReportWarning.CoverageAnalysisFailed)))

  test("an image that cannot be had never fails, and the log names the class of the error, never its message"):
    val noImage = coverageOf(Resource.eval(IO.raiseError[Path](IOException(s"pull failed: $canary"))))

    for
      replay <- replayOf(coverage = true)(finished(image().hour(amount = 5)))
      measured <- CapturedLogs.during(noImage.measure(replay))
    yield
      assertEquals(measured.result, (Coverage.NotMeasured, List(ReportWarning.CoverageAnalysisFailed)))
      assertEquals(measured.logs, List("coverage analysis failed: java.io.IOException"))

  test("an adapter that cannot be described leaves coverage not measured, with the warning 'describe failed'"):
    for
      pin <- CoverageFixtures.newPin
      replay <- CoverageFixtures
        .replay(pin, handler, coverage = true, finished(image().hour(amount = 5)))
        .transact(transactor)
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.NotMeasured, List(ReportWarning.DescribeFailed)))

  test("a scope the agent could not be given leaves coverage not measured, with the warning that says so"):
    val unusable = CoverageScope(includes = List("com.example.*,output=file"), excludes = Nil)

    for
      replay <- replayOf(coverage = true, scope = unusable)(Hour(HourStatus.Finished, coverage = None))
      measured <- coverage.measure(replay)
    yield assertEquals(measured, (Coverage.NotMeasured, List(ReportWarning.CoverageScopeUnusable)))

  test("a replay that does not exist never fails either"):
    assertIO(
      IO.randomUUID.flatMap(coverage.measure),
      (Coverage.NotMeasured, List(ReportWarning.CoverageAnalysisFailed))
    )
