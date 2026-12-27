package replay.engine.verdict

import io.circe.Json
import munit.FunSuite
import replay.domain.{CoverageScope, Description, Differences, Reason, ReasonKind, RuleKind, Verdict}
import replay.engine.calls.{CallFailure, CallsOutcome, RecordedCall}
import replay.engine.compare.{Comparison, Rules}
import replay.engine.fixture.Runs
import replay.engine.fixture.Values.{approved, call, json, proposed, shown}
import replay.recording.RecordedRun

class RunVerdictSpec extends FunSuite:

  private val description =
    Description(
      "scripted",
      taskTypes = Set("scripted"),
      states = Set("DONE"),
      CoverageScope(List("fixture.*"), Nil),
      Nil
    )

  private val recorded: RecordedRun = Runs.faithful("run-1")

  private def notReplayable(run: RecordedRun): Option[Reason] = ReplayableRun.of(run, description).left.toOption

  private val noCalls = CallsOutcome(failure = None, differences = Nil)
  private val unrecorded = CallsOutcome(Some(CallFailure.Unrecorded(call("fraud", "screen"))), Nil)
  private val malformedName = CallsOutcome(Some(CallFailure.MalformedName), Nil)

  private def returned(output: String): Outcome = Outcome.Returned(Some(output))

  private def verdict(
      outcome: Outcome,
      calls: CallsOutcome = noCalls,
      recordedOutput: String = """{"total":1}""",
      rules: Rules = new Rules(Nil)
  ): RunResult = RunVerdict.of(json(recordedOutput), outcome, calls, rules)

  test("a run of a task type the handler does not own is out of scope"):
    assertEquals(notReplayable(recorded.copy(taskType = "release-order")), Some(Reason.taskTypeOutOfScope))

  test("a run recorded in a state the handler does not know is out of scope"):
    assertEquals(notReplayable(recorded.copy(state = "ARCHIVED")), Some(Reason.stateOutOfScope))

  for (column, incomplete, reason) <- List(
      ("input", recorded.copy(input = None), Reason.inputMissing),
      ("calls", recorded.copy(calls = None), Reason.callsMissing),
      ("output", recorded.copy(output = None), Reason.outputMissing)
    )
  do
    test(s"a run with no $column is missing data, named by the column"):
      assertEquals(notReplayable(incomplete), Some(reason))

  test("a run that can be replayed, and each of its calls, prints without anything that was recorded"):
    val canary = Json.fromString("CANARY-1")
    val run = Runs.faithful("run-1", List(Runs.ask("quota", "reserve", canary)), result = canary)

    val replayable = ReplayableRun.of(run, description).toOption.get

    assertEquals(replayable.toString, "ReplayableRun(1 calls)")
    assertEquals(replayable.calls.map(_.toString), Vector("RecordedCall(quota.reserve)"))

  test("a call as the export holds it prints without its names, which may be recorded values too"):
    val written = RecordedCall.Written("CANARY-1", "CANARY-2", Json.Null, Json.Null)

    assert(!written.toString.contains("CANARY-"), written.toString)

  test("recorded calls that are not JSON are missing data"):
    assertEquals(notReplayable(recorded.copy(calls = Runs.bytes("[{"))), Some(Reason.callsMissing))

  test("recorded calls that are not a list of calls are missing data"):
    assertEquals(notReplayable(recorded.copy(calls = Runs.bytes("""{"service":"quota"}"""))), Some(Reason.callsMissing))

  private val callsWithAMalformedName =
    Runs.bytes("""[{"service":"ada@example.com","operation":"lookup","request":{},"response":{}}]""")

  test("a recorded call whose service is not shaped like a name is unit failed, not missing data"):
    assertEquals(notReplayable(recorded.copy(calls = callsWithAMalformedName)), Some(Reason.malformedCallName))

  test("a recorded output that is not JSON is missing data"):
    assertEquals(notReplayable(recorded.copy(output = Runs.bytes("ALLOCATED"))), Some(Reason.outputMissing))

  test("a run of the handler with all its data can be replayed"):
    assert(ReplayableRun.of(recorded, description).isRight)

  test("out of scope is decided before missing data"):
    assertEquals(
      notReplayable(recorded.copy(taskType = "release-order", input = None)),
      Some(Reason.taskTypeOutOfScope)
    )

  test("missing data is decided before a malformed name of a recorded call"):
    assertEquals(
      notReplayable(recorded.copy(calls = callsWithAMalformedName, output = None)),
      Some(Reason.outputMissing)
    )

  test("a run whose input the adapter could not decode is bad input"):
    assertEquals(verdict(Outcome.InputThrew).reason, Some(Reason.badInput))

  test("a run that exceeded its time limit is a timeout"):
    assertEquals(verdict(Outcome.TimedOut).reason, Some(Reason.timeout))

  test("a timeout stands whatever the run's calls came to"):
    assertEquals(verdict(Outcome.TimedOut, unrecorded).reason, Some(Reason.timeout))

  test("a run for which no adapter could be made is unit failed"):
    assertEquals(verdict(Outcome.AdapterNotMade).reason, Some(Reason.adapterNotMade))

  test("an output that is not JSON is unit failed"):
    assertEquals(verdict(returned("ALLOCATED")).reason, Some(Reason.outputNotJson))

  test("no output at all is unit failed"):
    assertEquals(verdict(Outcome.Returned(None)).reason, Some(Reason.outputNotJson))

  test("a call with a malformed name is unit failed"):
    assertEquals(verdict(returned("""{"total":1}"""), malformedName).reason, Some(Reason.malformedCallName))

  test("a call with a malformed name is unit failed also when the handler then threw"):
    assertEquals(verdict(Outcome.Threw(new RuntimeException), malformedName).reason, Some(Reason.malformedCallName))

  test("a call the recording lacks is an unrecorded call, named by service and operation"):
    val result = verdict(Outcome.Threw(new RuntimeException), unrecorded)

    assertEquals(result.reason, Some(Reason(ReasonKind.UnrecordedCall, "fraud.screen")))
    assertEquals(result.reason.map(_.verdict), Some(Verdict.Mismatch))

  test("an unrecorded call stands when the handler swallowed the exception and returned the recorded output"):
    assertEquals(
      verdict(returned("""{"total":1}"""), unrecorded).reason,
      Some(Reason.unrecordedCall(call("fraud", "screen")))
    )

  test("unit failed is decided before an unrecorded call"):
    assertEquals(verdict(returned("ALLOCATED"), unrecorded).reason, Some(Reason.outputNotJson))

  test("a handler that threw is a new-path error, named by the class of what it threw"):
    val thrown = new IllegalArgumentException("no quota for ada@example.com")

    assertEquals(
      verdict(Outcome.Threw(thrown)).reason,
      Some(Reason(ReasonKind.NewPathError, "java.lang.IllegalArgumentException"))
    )

  test("an output that differs from the recorded one is a difference, named by its paths"):
    val result =
      verdict(returned("""{"total":2,"status":"REJECTED"}"""), recordedOutput = """{"total":1,"status":"OK"}""")

    assertEquals(result.reason, Some(Reason(ReasonKind.Difference, "state:/status, state:/total")))
    assertEquals(shown(result.differences.kept), List("state:/status changed", "state:/total changed"))

  test("a request that differs from the recorded one is a difference"):
    val amountChanged = Comparison.request(call("quota", "reserve"), json("""{"amount":1}"""), json("""{"amount":2}"""))
    val differing = CallsOutcome(failure = None, amountChanged)

    assertEquals(
      verdict(returned("""{"total":1}"""), differing).reason,
      Some(Reason(ReasonKind.Difference, "call:quota.reserve:request/amount"))
    )

  test("a difference a proposed rule would accept is still a difference, and the rule is counted"):
    val rule = proposed(RuleKind.Expected, "state:/total")

    val result = verdict(returned("""{"total":2}"""), rules = new Rules(List(rule)))

    assertEquals(result.reason, Some(Reason(ReasonKind.Difference, "state:/total")))
    assertEquals(result.applied, List(rule))

  test("differences that approved expected rules all accept are an expected mismatch, named by the rules"):
    val rules = List(approved(RuleKind.Expected, "state:/warehouseId"), approved(RuleKind.Expected, "state:/warehouse"))

    val result = verdict(
      returned("""{"total":1,"warehouseId":"BKK"}"""),
      recordedOutput = """{"total":1,"warehouse":"BKK"}""",
      rules = new Rules(rules)
    )

    assertEquals(result.reason, Some(Reason(ReasonKind.ApprovedRules, "state:/warehouse, state:/warehouseId")))
    assertEquals(shown(result.differences.kept), List("state:/warehouse missing", "state:/warehouseId added"))
    assertEquals(result.applied.toSet, rules.toSet)

  test("one unexplained difference beside the accepted ones makes the run a mismatch, named by that difference"):
    val result = verdict(
      returned("""{"total":2,"warehouseId":"BKK"}"""),
      recordedOutput = """{"total":1,"warehouseId":"CNX"}""",
      rules = new Rules(List(approved(RuleKind.Expected, "state:/warehouseId")))
    )

    assertEquals(result.reason, Some(Reason(ReasonKind.Difference, "state:/total")))
    assertEquals(shown(result.differences.kept), List("state:/total changed", "state:/warehouseId changed"))

  test("an output equal to the recorded one is a Match"):
    assertEquals(verdict(returned("""{"total":1}""")), RunResult(reason = None, Differences.none, Nil))

  test("a run whose only differences an approved rule drops is a Match, and the rule is counted"):
    val rule = approved(RuleKind.Ignore, "state:/generatedAt")

    val result = verdict(
      returned("""{"total":1,"generatedAt":"now"}"""),
      recordedOutput = """{"total":1,"generatedAt":"then"}""",
      rules = new Rules(List(rule))
    )

    assertEquals(result.reason, None)
    assertEquals(result.applied, List(rule))

  test("the output is compared as JSON, not as text"):
    assertEquals(verdict(returned("""{ "total" : 1.0 }""")).reason, None)

  test("a recorded value used as a field name or thrown in a message appears in no reason and no difference"):
    val email = "ada@example.com"
    val byMember = verdict(
      returned(Json.obj("byMember" -> Json.obj(email -> Json.fromInt(2))).noSpaces),
      recordedOutput =
        Json.obj("byMember" -> Json.obj(email -> Json.fromInt(1), "bob@example.com" -> Json.fromInt(1))).noSpaces
    )
    val thrown = verdict(Outcome.Threw(new IllegalStateException(s"no quota for $email")))

    assertEquals(byMember.reason, Some(Reason(ReasonKind.Difference, "state:/byMember/*")))
    assertEquals(shown(byMember.differences.kept), List("state:/byMember/* changed", "state:/byMember/* missing"))
    assert(!s"$byMember $thrown".contains("example.com"))
