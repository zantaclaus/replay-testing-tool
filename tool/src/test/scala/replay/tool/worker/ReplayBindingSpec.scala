package replay.tool.worker

import munit.FunSuite
import replay.domain.{CoverageScope, Description, ImageHandler, ImageManifest}
import replay.tool.database.ReplayRows
import replay.tool.images.ImagePin
import replay.tool.queue.HourCoverage
import replay.tool.replays.ReplaySubject
import replay.tool.vocabulary.ReportWarning

import java.time.Instant

class ReplayBindingSpec extends FunSuite:

  private val withCoverage =
    ReplaySubject("price-order", ImagePin(ReplayRows.imageCommit, ReplayRows.imageDigest), lanes = 4, coverage = true)
  private val withoutCoverage = withCoverage.copy(coverage = false)

  private val manifest = ImageManifest(
    commit = ReplayRows.imageCommit,
    builtAt = Instant.parse("2026-12-08T03:00:00Z"),
    adapterApi = 1,
    handlers = List(ImageHandler("price-order", "com.example.pricing.PricingAdapter")),
    classPath = Nil,
    testJars = Nil,
    sourceRoots = Nil
  )

  private def described(includes: String): Either[ReportWarning, Description] =
    Right(
      Description("price-order", Set("price-order"), Set("priced"), CoverageScope(List(includes), Nil), rules = Nil)
    )

  private val usable = described(includes = "com.example.pricing.*")

  private def notRecorded(warning: ReportWarning) = Left(HourCoverage.NotRecorded(warning))

  test("a replay with coverage on gets the agent, told to measure the scope the adapter described"):
    val agent = ReplayBinding.agentOption(withCoverage, manifest, usable)

    assert(agent.exists(_.startsWith("includes=com.example.pricing.*,")), agent)

  test("a replay started without coverage gets no agent, and its hours are saved as coverage off"):
    assertEquals(ReplayBinding.agentOption(withoutCoverage, manifest, usable), Left(HourCoverage.Off))

  test("an adapter that gave no description gets no agent, and its hours say why"):
    assertEquals(
      ReplayBinding.agentOption(withCoverage, manifest, Left(ReportWarning.DescribeFailed)),
      notRecorded(ReportWarning.DescribeFailed)
    )

  test("a handler the image's manifest does not name gets no agent: there is no adapter to leave out"):
    assertEquals(
      ReplayBinding.agentOption(withCoverage, manifest.copy(handlers = Nil), usable),
      notRecorded(ReportWarning.DescribeFailed)
    )

  test("a scope the agent cannot be given gets no agent, and its hours say that the scope is unusable"):
    assertEquals(
      ReplayBinding.agentOption(withCoverage, manifest, described(includes = "com.example.*,output=file")),
      notRecorded(ReportWarning.CoverageScopeUnusable)
    )

  test("an hour without data, of a JVM that ran with the agent, is an hour without coverage"):
    assertEquals(
      ReplayBinding.withoutData(Right("includes=*"), agentDropped = false),
      HourCoverage.NotRecorded(ReportWarning.HourWithoutCoverage)
    )

  test("an hour of a JVM that only started without the agent it was given says that the agent failed"):
    assertEquals(
      ReplayBinding.withoutData(Right("includes=*"), agentDropped = true),
      HourCoverage.NotRecorded(ReportWarning.CoverageAgentFailed)
    )

  test("an hour of a JVM that was given no agent is saved with the reason it was given none"):
    val reasons = List(HourCoverage.Off, HourCoverage.NotRecorded(ReportWarning.DescribeFailed))

    assertEquals(reasons.map(reason => ReplayBinding.withoutData(Left(reason), agentDropped = false)), reasons)
