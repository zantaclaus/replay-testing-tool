package replay.tool.coverage

import cats.effect.{IO, Resource}
import doobie.implicits.*
import fs2.io.file.Files as TemporaryFiles
import replay.domain.CoverageScope
import replay.tool.coverage.CoverageFixtures.{Hour, finished}
import replay.tool.database.PostgresSuite
import replay.tool.images.ImageFolder
import replay.tool.queue.HourStatus
import replay.tool.replays.{ImageProblem, Replays}
import replay.tool.report.*
import replay.tool.vocabulary.ReportWarning
import replay.tool.{CapturedLogs, TestSettings}

import java.io.IOException
import java.nio.file.Files

class ReplayCoverageSpec extends PostgresSuite:

  private val image = ResourceSuiteLocalFixture("image", PricingImage.unpacked)
  private val noEngine = ResourceSuiteLocalFixture("no engine", TemporaryFiles[IO].tempDirectory.map(_.toNioPath))

  override def munitFixtures = super.munitFixtures ++ List(image, noEngine)

  private val handler = PricingImage.handler
  private val canary = "CANARY-7d1f0c93"

  private def coverageOf(image: Resource[IO, ImageFolder]): ReplayCoverage =
    val settings = TestSettings.replay.copy(engineClassPath = noEngine())
    val descriptions = Descriptions(transactor, settings, _ => image.map(_.path))
    val replays = Replays(transactor, _ => IO.pure(Left(ImageProblem.UnknownImage)), lanes = 4, 1)
    ReplayCoverage(transactor, replays.subject, descriptions, Sources(transactor), _ => image)

  private def coverage: ReplayCoverage = coverageOf(Resource.pure(image().imageFolder))

  private def notMeasured(warning: ReportWarning) = CoverageOutcome(Coverage.NotMeasured, List(warning))

  /** A replay of an image whose description is already kept, as it is once the replay's hours ran. */
  private def replayOf(coverage: Boolean, scope: CoverageScope = PricingImage.scope)(hours: Hour*) =
    for
      pin <- CoverageFixtures.newPin
      _ <- CoverageFixtures.storeDescription(pin, CoverageFixtures.description(handler, scope)).transact(transactor)
      replay <- CoverageFixtures.replay(pin, handler, coverage, hours*).transact(transactor)
    yield replay

  private def storedSourceWith(text: String): IO[Int] =
    sql"SELECT count(*) FROM image_source WHERE source LIKE ${s"%$text%"}".query[Int].unique.transact(transactor)

  test("a replay whose every hour finished with execution data is measured over the union of its hours"):
    for
      replay <- replayOf(coverage = true)(finished(image().hour(amount = 5)), finished(image().hour(amount = 500)))
      measured <- coverage.measure(replay)
    yield assertEquals(
      measured,
      CoverageOutcome(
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
        measured <- CapturedLogs.during(coverageOf(Resource.pure(withCredential.imageFolder)).measure(replay))
        stored <- storedSourceWith(canary)
      yield
        measured.result match
          case CoverageOutcome(Coverage.Measured(_, _, List(file), skippedSources), Nil) =>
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
    yield assertEquals(measured, notMeasured(ReportWarning.HourWithoutCoverage))

  test("an hour that finished without execution data leaves coverage not measured"):
    for
      replay <- replayOf(coverage = true)(
        finished(image().hour(amount = 5)),
        Hour(HourStatus.Finished, coverage = None)
      )
      measured <- coverage.measure(replay)
    yield assertEquals(measured, notMeasured(ReportWarning.HourWithoutCoverage))

  test("an hour that says why it recorded no execution data gives that warning"):
    val agentFailed = Some(ReportWarning.CoverageAgentFailed.word)

    for
      replay <- replayOf(coverage = true)(Hour(HourStatus.Finished, coverage = None, coverageFailure = agentFailed))
      measured <- coverage.measure(replay)
    yield assertEquals(measured, notMeasured(ReportWarning.CoverageAgentFailed))

  test("execution data that cannot be read fails, for the report to say that coverage was not analysed"):
    for
      replay <- replayOf(coverage = true)(
        finished(image().hour(amount = 5)),
        finished("not execution data".getBytes)
      )
      _ <- coverage.measure(replay).intercept[IOException]
    yield ()

  test("an image that cannot be had fails with the error of the image"):
    val noImage = coverageOf(Resource.eval(IO.raiseError[ImageFolder](IOException(s"pull failed: $canary"))))

    replayOf(coverage = true)(finished(image().hour(amount = 5))).flatMap(noImage.measure).intercept[IOException]

  test("an adapter that cannot be described leaves coverage not measured, with the warning 'describe failed'"):
    for
      pin <- CoverageFixtures.newPin
      replay <- CoverageFixtures
        .replay(pin, handler, coverage = true, finished(image().hour(amount = 5)))
        .transact(transactor)
      measured <- coverage.measure(replay)
    yield assertEquals(measured, notMeasured(ReportWarning.DescribeFailed))

  test("a scope the agent could not be given leaves coverage not measured, with the warning that says so"):
    val unusable = CoverageScope(includes = List("com.example.*,output=file"), excludes = Nil)

    for
      replay <- replayOf(coverage = true, scope = unusable)(Hour(HourStatus.Finished, coverage = None))
      measured <- coverage.measure(replay)
    yield assertEquals(measured, notMeasured(ReportWarning.CoverageScopeUnusable))

  test("a replay that does not exist fails"):
    IO.randomUUID.flatMap(coverage.measure).attempt.map(measured => assert(measured.isLeft, measured))
