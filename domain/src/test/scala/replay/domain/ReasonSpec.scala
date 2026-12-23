package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.{call, changed, path, pattern}

class ReasonSpec extends FunSuite:

  test("a run of another handler or in an unknown state is out of scope, named by which"):
    assertEquals(Reason.taskTypeOutOfScope, Reason(ReasonKind.OutOfScope, "task type"))
    assertEquals(Reason.stateOutOfScope, Reason(ReasonKind.OutOfScope, "state"))

  test("missing data is named by its column"):
    assertEquals(
      List(Reason.inputMissing, Reason.callsMissing, Reason.outputMissing).map(_.detail),
      List("input", "calls", "output")
    )

  test("a timeout is named by the setting that holds the limit"):
    assertEquals(Reason.timeout, Reason(ReasonKind.Timeout, "REPLAY_RUN_TIME_LIMIT"))

  test("a unit failure is named by what failed"):
    assertEquals(
      List(Reason.outputNotJson, Reason.malformedCallName, Reason.adapterNotMade).map(_.detail),
      List("output", "call name", "adapter")
    )

  test("an unrecorded call is named by service and operation"):
    assertEquals(Reason.unrecordedCall(call("fraud", "screen")), Reason(ReasonKind.UnrecordedCall, "fraud.screen"))

  test("a new-path error keeps the class of what was thrown and never its message"):
    val thrown = IllegalStateException("member ada@example.com has no quota")

    assertEquals(Reason.newPathError(thrown), Reason(ReasonKind.NewPathError, "java.lang.IllegalStateException"))

  test("a difference is named by its paths"):
    val differences = Differences.of(List(changed("state:/total"), changed("state:/lines/*/status")))

    assertEquals(Reason.difference(differences).detail, "state:/lines/*/status, state:/total")

  test("a difference names its first 3 paths and counts the rest"):
    val differences = Differences.of(List("a", "b", "c", "d", "e").map(field => changed(s"state:/$field")))

    assertEquals(Reason.difference(differences).detail, "state:/a, state:/b, state:/c +2 more")

  test("a path with two kinds of difference is named once and is not counted among the rest"):
    val renamed =
      List(Difference(path("state:/a"), DifferenceKind.Missing), Difference(path("state:/a"), DifferenceKind.Added))

    assertEquals(Reason.difference(Differences.of(renamed :+ changed("state:/b"))).detail, "state:/a, state:/b")

  test("the rest is counted beyond the 20 differences kept"):
    val differences = Differences.of((1 to 30).map(number => changed(f"state:/field$number%02d")))

    assertEquals(Reason.difference(differences).detail, "state:/field01, state:/field02, state:/field03 +27 more")

  test("runs with the same differences have the same reason, so they form one group"):
    val one = Differences.of(List(Path.state(List("lines", "0", "total"))).map(Difference(_, DifferenceKind.Changed)))
    val other = Differences.of(List(Path.state(List("lines", "7", "total"))).map(Difference(_, DifferenceKind.Changed)))

    assertEquals(Reason.difference(one), Reason.difference(other))

  test("approved rules are named by their patterns, sorted, each once"):
    val applied = List(
      pattern("state:/lines/*/warehouseId"),
      pattern("state:/lines/*/warehouse"),
      pattern("state:/lines/*/warehouseId")
    )

    assertEquals(
      Reason.approvedRules(applied),
      Reason(ReasonKind.ApprovedRules, "state:/lines/*/warehouse, state:/lines/*/warehouseId")
    )

  test("the group of what is left over keeps its kind"):
    assertEquals(Reason.other(ReasonKind.Difference), Reason(ReasonKind.Difference, "other"))

  test("the verdict of a reason is the verdict of its kind"):
    assertEquals(Reason.badInput.verdict, Verdict.CouldNotReplay)
    assertEquals(Reason.unrecordedCall(call("fraud", "screen")).verdict, Verdict.Mismatch)
    assertEquals(Reason.approvedRules(Nil).verdict, Verdict.ExpectedMismatch)
