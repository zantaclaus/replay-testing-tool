package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.rule

class RuleHitsSpec extends FunSuite:

  private val traceId = rule(RuleKind.Ignore, "call:*.*:request/traceId")
  private val rounding = rule(RuleKind.Expected, "state:/lines/*/total")

  test("a rule that applied in a run has one hit for that run"):
    assertEquals(RuleHits.oneRun(List(traceId)).of(traceId), 1L)

  test("a rule that applied at several paths of one run still has one hit"):
    assertEquals(RuleHits.oneRun(List(traceId, traceId)).of(traceId), 1L)

  test("a rule no run hit has zero hits"):
    assertEquals(RuleHits.oneRun(List(traceId)).of(rounding), 0L)
    assertEquals(RuleHits.none.of(traceId), 0L)

  test("hits add up per rule over runs"):
    val hits = RuleHits.oneRun(List(traceId)) + RuleHits.oneRun(List(traceId, rounding)) + RuleHits.none

    assertEquals(hits.of(traceId), 2L)
    assertEquals(hits.of(rounding), 1L)

  test("two rules of different kinds on one pattern are counted apart"):
    val masked = rule(RuleKind.Mask, "state:/lines/*/total")

    val hits = RuleHits.oneRun(List(rounding)) + RuleHits.oneRun(List(rounding, masked))

    assertEquals(hits.of(rounding), 2L)
    assertEquals(hits.of(masked), 1L)

  test("a proposed rule and the same rule once approved share their hits"):
    assertEquals(RuleHits.oneRun(List(rounding)).of(rounding.copy(approved = false)), 1L)

  test("the sum of hits does not depend on the order of the runs"):
    val runs =
      List(RuleHits.oneRun(List(traceId)), RuleHits.oneRun(List(rounding)), RuleHits.oneRun(List(traceId, rounding)))

    assertEquals(runs.reverse.reduce(_ + _), runs.reduce(_ + _))
