package replay.domain

import io.circe.parser.decode
import io.circe.syntax.*
import io.circe.{Decoder, Encoder, Json}
import munit.FunSuite
import replay.domain.Fixtures.*

class JsonSpec extends FunSuite:

  private def readsBack[A: Encoder: Decoder](value: A)(using munit.Location): Unit =
    assertEquals(decode[A](value.asJson.noSpaces), Right(value))

  private val nonMatchRun = NonMatchRun(
    Position(file = 2, row = 24_999),
    runId = "run-000123",
    Reason.difference(Differences.of(List(changed("state:/lines/*/total")))),
    Differences.of(
      List(changed("state:/lines/*/total"), Difference(path("call:quota.reserve"), DifferenceKind.Missing))
    )
  )

  private val description = Description(
    handler = "allocate-order",
    taskTypes = Set("allocate-order"),
    states = Set("ALLOCATED", "REJECTED"),
    CoverageScope(List("com.example.allocation.*"), Nil),
    List(
      rule(RuleKind.Ignore, "call:*.*:request/traceId"),
      rule(RuleKind.Expected, "state:/lines/*/total").copy(approved = false)
    )
  )

  test("an hour is written as its ten digits"):
    assertEquals(hour("2026120109").asJson, Json.fromString("2026120109"))

  test("the verdicts are written with fixed words"):
    assertEquals(
      Verdict.values.toList.map(_.asJson.asString.get),
      List("match", "expected mismatch", "mismatch", "couldn't replay")
    )

  test("the difference kinds are written with fixed words"):
    assertEquals(DifferenceKind.values.toList.map(_.asJson.asString.get), List("missing", "added", "changed", "type"))

  test("the rule kinds are written with fixed words"):
    assertEquals(RuleKind.values.toList.map(_.asJson.asString.get), List("ignore", "presence", "mask", "expected"))

  test("a non-Match run is written with its position, run id, reason and differences"):
    val expected = """{
      "position": {"file": 2, "row": 24999},
      "runId": "run-000123",
      "reason": {"kind": "difference", "detail": "state:/lines/*/total"},
      "differences": {
        "kept": [
          {"path": "call:quota.reserve", "kind": "missing"},
          {"path": "state:/lines/*/total", "kind": "changed"}
        ],
        "total": 2
      }
    }"""

    assertEquals(Right(nonMatchRun.asJson), io.circe.parser.parse(expected))

  test("rule hits are written as one entry per rule, sorted by pattern"):
    val hits = RuleHits.oneRun(
      List(rule(RuleKind.Expected, "state:/lines/*/total"), rule(RuleKind.Ignore, "call:*.*:request/traceId"))
    )
    val expected = """[
      {"kind": "ignore", "pattern": "call:*.*:request/traceId", "runs": 1},
      {"kind": "expected", "pattern": "state:/lines/*/total", "runs": 1}
    ]"""

    assertEquals(Right(hits.asJson), io.circe.parser.parse(expected))

  test("every value reads back from what was written"):
    readsBack(hour("2026120109"))
    Verdict.values.foreach(readsBack(_))
    ReasonKind.values.foreach(readsBack(_))
    DifferenceKind.values.foreach(readsBack(_))
    RuleKind.values.foreach(readsBack(_))
    readsBack(path("call:quota.reserve:request/items/*/sku"))
    readsBack(pattern("state:/lines/**/total"))
    readsBack(nonMatchRun)
    readsBack(description)
    readsBack(VerdictCounts(matched = 5, expectedMismatch = 4, mismatch = 3, couldNotReplay = 2, replayErrors = 1))
    readsBack(RuleHits.oneRun(description.rules) + RuleHits.oneRun(description.rules.take(1)))

  test("a field this version does not know is ignored, so an older instance reads what a newer one wrote"):
    val newer = nonMatchRun.asJson.mapObject(_.add("lane", Json.fromInt(3)))

    assertEquals(newer.as[NonMatchRun], Right(nonMatchRun))

  test("a word outside the fixed words does not decode, and the failure does not repeat it"):
    val failure = decode[Verdict]("\"ada@example.com\"").left.map(_.getMessage)

    assert(failure.isLeft)
    assert(!failure.left.exists(_.contains("ada@example.com")), failure)

  test("a path that was not generalised is generalised as it is read, so what it held goes no further"):
    assertEquals(
      decode[Difference]("""{"path": "state:/members/ada@example.com/tier", "kind": "changed"}"""),
      Right(changed("state:/members/*/tier"))
    )

  test("text that never was a path does not decode, and the failure does not repeat it"):
    val failure = decode[Difference]("""{"path": "members/ada@example.com/tier", "kind": "changed"}""").left
      .map(_.getMessage)

    assert(failure.isLeft)
    assert(!failure.left.exists(_.contains("ada@example.com")), failure)

  test("text that is not an hour does not decode"):
    assert(decode[Hour]("\"2026120124\"").isLeft)

  test("text that is not a rule pattern does not decode"):
    assert(
      decode[Rule]("""{"kind": "ignore", "pattern": "state:/lines/0", "approved": true, "why": "agreed"}""").isLeft
    )
