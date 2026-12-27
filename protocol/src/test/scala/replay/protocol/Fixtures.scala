package replay.protocol

import replay.domain.*
import replay.domain.Fixtures.hour

import java.util.UUID
import scala.concurrent.duration.DurationInt

object Fixtures:

  val attempt: AttemptId =
    AttemptId(UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01"), hour("2026120109"), number = 2)

  private val totalChanged = Difference(Path.state(List("lines", "0", "total")), DifferenceKind.Changed)
  private val rounding = Reason.difference(Differences.of(List(totalChanged)))

  def nonMatchRun(row: Long, runId: String = "run-000123"): NonMatchRun =
    NonMatchRun(Position(file = 0, row), runId, rounding, Differences.of(List(totalChanged)))

  val hourDone: FromEngine = FromEngine.HourDone(
    attempt,
    VerdictCounts(matched = 48_210, expectedMismatch = 1_200, mismatch = 580, couldNotReplay = 10, replayErrors = 4),
    List(HourGroup(rounding, runs = 580, first = Position(file = 0, row = 17))),
    RuleHits.oneRun(
      List(
        Rule(RuleKind.Ignore, RulePattern.parse("call:*.*:request/traceId").get, approved = true, "generated per run")
      )
    ),
    coverageChunks = 1,
    HourTimings(waiting = 40.millis, replaying = 95.seconds)
  )

  val startHour: ToEngine = ToEngine.StartHour(attempt, runTimeLimit = 30.seconds, maxNonMatchRuns = 10_000)
  val ready: FromEngine = FromEngine.Ready(protocol = Protocol.Version, adapterApi = 1)
  val coverage: FromEngine = FromEngine.Coverage(attempt, CoverageChunk(Array[Byte](1, 2, 3)))

  val toEngine: List[ToEngine] = List(
    startHour,
    ToEngine.CancelHour(attempt),
    ToEngine.Shutdown
  )

  val fromEngine: List[FromEngine] = List(
    ready,
    FromEngine.StartFailed(
      StartFailure.AdapterNotLoaded,
      Some(DescribeFailure(AdapterFault.AdapterThrew, Some("com.example.Replay"), Some("java.lang.LinkageError")))
    ),
    FromEngine.Progress(attempt, runsDone = 12_500, runsTotal = 50_000),
    FromEngine.NonMatchRuns(attempt, List(nonMatchRun(row = 17), nonMatchRun(row = 42))),
    coverage,
    hourDone,
    FromEngine.HourFailed(attempt, HourFailure.UnreadableExport, exception = Some("java.io.IOException")),
    FromEngine.HourCancelled(attempt),
    FromEngine.EngineFailed("lane-3", "java.lang.StackOverflowError")
  )

  def bytesOf[A: io.circe.Encoder](frames: A*): Array[Byte] =
    frames.flatMap(frame => Framing.encode(frame).fold(error => throw AssertionError(error), _.toSeq)).toArray
