package replay.engine

import munit.FunSuite
import replay.domain.{Reason, VerdictCounts}
import replay.engine.fixture.EngineHarness.{attempt, inMemory}
import replay.engine.fixture.{EngineHarness, Runs}
import replay.engine.image.{Adapters, ImageClassLoader, LoadedAdapter}
import replay.protocol.{AdapterFault, DescribeFailure}
import replay.recording.RecordedRun

import java.io.File
import java.nio.file.Path
import java.time.Instant
import scala.concurrent.duration.DurationInt

/** Adapters written with the kit, in the engine as it loads them from an image: with a Scala 2.13 library of their own,
  * beside the engine's. They are among the kit's own tests.
  */
class KitAdapterSpec extends FunSuite:

  private lazy val image =
    ImageClassLoader(sys.props("replay.kitAdapters").split(File.pathSeparator).toList.map(Path.of(_)))

  private def adapter(className: String): Either[DescribeFailure, LoadedAdapter] = Adapters.load(image, className)

  /** A run of `replay.kit.WaitingReplay`, which asks the service what its input says and returns the answer. */
  private def recorded(input: String): RecordedRun =
    RecordedRun(
      runId = s"run-$input",
      taskType = "waiting",
      state = "DONE",
      recordedAt = Instant.parse("2026-12-01T02:00:00Z"),
      input = Runs.bytes(s""""$input""""),
      calls = Runs.bytes(s"""[{"service":"svc","operation":"ask","request":"$input","response":"here"}]"""),
      output = Runs.bytes("\"HERE\"")
    )

  private def harness(runs: String*): EngineHarness =
    val waiting = adapter("replay.kit.WaitingReplay").fold(fault => throw new AssertionError(fault), identity)
    val hour = inMemory(Vector(runs.toVector.map(recorded)))
    new EngineHarness(lanes = 1, _ => Right(hour), () => None, make = _ => waiting.make(), described = waiting)

  test("a run of a kit adapter is a Match when its calls and its output are those recorded"):
    val replayed = harness("one", "two").replay(attempt("2026120109"))

    assertEquals(replayed.done.counts, VerdictCounts(2, 0, 0, 0, 0))

  test("a run of a kit adapter that waits for ever is a timeout, and the lane replays the runs after it"):
    val replayed = harness("one", "wait", "two").replay(attempt("2026120109"), runTimeLimit = 2.seconds)

    assertEquals(replayed.done.counts.matched, 2L)
    assertEquals(replayed.nonMatchRuns.map(run => (run.runId, run.reason)), List(("run-wait", Reason.timeout)))

  test("a kit adapter with a fake that cannot be derived is named with the class of the refusal"):
    val underivable = "replay.kit.HandlerReplaySpec$UnderivableFakeReplay"

    assertEquals(
      adapter(underivable).left.toOption,
      Some(DescribeFailure(AdapterFault.AdapterThrew, Some(underivable), Some("replay.kit.ErasedType")))
    )
