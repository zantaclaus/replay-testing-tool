package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.{call, changed}

class VerdictCountsSpec extends FunSuite:

  private val mismatch = Reason.difference(Differences.of(List(changed("state:/total"))))

  test("a Match counts as one matched run"):
    assertEquals(
      VerdictCounts.oneMatch,
      VerdictCounts(matched = 1, expectedMismatch = 0, mismatch = 0, couldNotReplay = 0, replayErrors = 0)
    )

  test("a run counts under the verdict of its reason"):
    assertEquals(VerdictCounts.oneRun(mismatch).mismatch, 1L)
    assertEquals(VerdictCounts.oneRun(Reason.approvedRules(Nil)).expectedMismatch, 1L)
    assertEquals(VerdictCounts.oneRun(Reason.stateOutOfScope).couldNotReplay, 1L)

  test("every run counts exactly once"):
    val reasons =
      List(Reason.badInput, mismatch, Reason.approvedRules(Nil), Reason.unrecordedCall(call("fraud", "screen")))

    for reason <- reasons do assertEquals(VerdictCounts.oneRun(reason).runs, 1L, reason.kind.word)

  test("bad input, a timeout and a unit failure count as replay errors"):
    for reason <- List(Reason.badInput, Reason.timeout, Reason.outputNotJson) do
      assertEquals(VerdictCounts.oneRun(reason).replayErrors, 1L, reason.kind.word)

  test("out of scope and missing data could not be replayed but are not replay errors"):
    for reason <- List(Reason.taskTypeOutOfScope, Reason.inputMissing) do
      val counts = VerdictCounts.oneRun(reason)

      assertEquals(counts.couldNotReplay, 1L, reason.kind.word)
      assertEquals(counts.replayErrors, 0L, reason.kind.word)

  test("counts add up per verdict"):
    val sum = VerdictCounts.oneMatch + VerdictCounts.oneMatch + VerdictCounts.oneRun(mismatch) + VerdictCounts.oneRun(
      Reason.timeout
    )

    assertEquals(
      sum,
      VerdictCounts(matched = 2, expectedMismatch = 0, mismatch = 1, couldNotReplay = 1, replayErrors = 1)
    )
    assertEquals(sum.runs, 4L)

  test("counts are read by verdict"):
    val counts = VerdictCounts(matched = 4, expectedMismatch = 3, mismatch = 2, couldNotReplay = 1, replayErrors = 0)

    assertEquals(Verdict.values.toList.map(counts.of), List(4L, 3L, 2L, 1L))

  test("the error share is the replay errors over all runs"):
    val counts = VerdictCounts(matched = 97, expectedMismatch = 0, mismatch = 0, couldNotReplay = 3, replayErrors = 2)

    assertEquals(counts.errorShare, 0.02)

  test("the error share of no runs is zero"):
    assertEquals(VerdictCounts.none.errorShare, 0.0)
