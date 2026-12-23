package replay.protocol

import replay.domain.*

import java.util.UUID
import scala.concurrent.duration.DurationInt

object Fixtures:

  val attempt: AttemptId =
    AttemptId(UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01"), Hour.parse("2026120109").get, number = 2)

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

  val toEngine: List[ToEngine] = List(
    ToEngine.StartHour(attempt, runTimeLimit = 30.seconds, maxNonMatchRuns = 10_000),
    ToEngine.CancelHour(attempt),
    ToEngine.Shutdown
  )

  val fromEngine: List[FromEngine] = List(
    FromEngine.Ready(protocol = Protocol.Version, adapterApi = 1),
    FromEngine.StartFailed(StartFailure.AdapterNotLoaded),
    FromEngine.Progress(attempt, runsDone = 12_500, runsTotal = 50_000),
    FromEngine.NonMatchRuns(attempt, List(nonMatchRun(row = 17), nonMatchRun(row = 42))),
    FromEngine.Coverage(attempt, CoverageChunk(Array[Byte](1, 2, 3))),
    hourDone,
    FromEngine.HourFailed(attempt, HourFailure.NoExport),
    FromEngine.HourCancelled(attempt)
  )

  def bytesOf[A: io.circe.Encoder](frames: A*): Array[Byte] =
    frames.flatMap(frame => Framing.encode(frame).fold(error => throw AssertionError(error), _.toSeq)).toArray
