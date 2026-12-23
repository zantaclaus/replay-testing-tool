package replay.domain

import munit.FunSuite
import replay.domain.ReasonKind.*

class ReasonKindSpec extends FunSuite:

  test("the reason kinds are written with the words of the requirement"):
    val words = ReasonKind.values.toList.map(_.word)

    assertEquals(
      words,
      List(
        "out of scope",
        "missing data",
        "bad input",
        "timeout",
        "unit failed",
        "unrecorded call",
        "new-path error",
        "difference",
        "approved rules"
      )
    )

  test("bad input, timeout and unit failed are the replay errors"):
    assertEquals(ReasonKind.values.filter(_.isReplayError).toSet, Set(BadInput, Timeout, UnitFailed))

  test("a run that was out of scope, lacked data or hit a replay error could not be replayed"):
    for kind <- List(OutOfScope, MissingData, BadInput, Timeout, UnitFailed) do
      assertEquals(kind.verdict, Verdict.CouldNotReplay, kind.word)

  test("an unrecorded call, a new-path error and an unexplained difference are a Mismatch"):
    for kind <- List(UnrecordedCall, NewPathError, Difference) do
      assertEquals(kind.verdict, Verdict.Mismatch, kind.word)

  test("differences that approved rules accept are an Expected mismatch"):
    assertEquals(ApprovedRules.verdict, Verdict.ExpectedMismatch)

  test("no reason kind is a Match"):
    assert(ReasonKind.values.forall(_.verdict != Verdict.Match))
