package replay.tool.report

import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite
import replay.tool.report.SignOffCheck.*

class SignOffSpec extends FunSuite:

  private val everyCheckPasses = List(
    EveryHourFinished(finished = 72, total = 72),
    ErrorShare(share = 0.002, atMost = 0.01),
    FullDays(days = 3, atLeast = 3),
    CoverageMeasured(measured = true),
    CoverageGaps(longestGap = Some(12), atMost = 20)
  )

  test("a replay is ready to sign off when every check passes"):
    assert(SignOff(everyCheckPasses).ready)

  for (failing, at) <- List(
      EveryHourFinished(finished = 71, total = 72),
      ErrorShare(share = 0.011, atMost = 0.01),
      FullDays(days = 2, atLeast = 3),
      CoverageMeasured(measured = false),
      CoverageGaps(longestGap = Some(21), atMost = 20)
    ).zipWithIndex
  do
    test(s"a replay is not ready when only ${failing.productPrefix} fails"):
      assert(!SignOff(everyCheckPasses.updated(at, failing)).ready)

  test("the error share passes at its threshold and fails above it"):
    assert(ErrorShare(share = 0.01, atMost = 0.01).passed)
    assert(!ErrorShare(share = 0.0101, atMost = 0.01).passed)

  test("full days pass at the number asked for, and zero days asked for always pass"):
    assert(FullDays(days = 3, atLeast = 3).passed)
    assert(FullDays(days = 0, atLeast = 0).passed)

  test("the longest gap passes at its threshold and fails above it"):
    assert(CoverageGaps(longestGap = Some(20), atMost = 20).passed)
    assert(!CoverageGaps(longestGap = Some(21), atMost = 20).passed)

  test("code with no gap at all passes the gap check"):
    assert(CoverageGaps(longestGap = Some(0), atMost = 0).passed)

  test("the gap check fails when coverage was not measured, because there is no gap to judge"):
    assert(!CoverageGaps(longestGap = None, atMost = 20).passed)

  test("a check is written with its name in plain words, its numbers and whether it passed"):
    assertEquals(
      (ErrorShare(share = 0.002, atMost = 0.01): SignOffCheck).asJson,
      Json.obj(
        "check" -> "error share".asJson,
        "share" -> 0.002.asJson,
        "atMost" -> 0.01.asJson,
        "passed" -> true.asJson
      )
    )

  test("the five checks are named every hour finished, error share, full days, coverage measured, coverage gaps"):
    assertEquals(
      everyCheckPasses.map(_.asJson.hcursor.get[String]("check")),
      List("every hour finished", "error share", "full days", "coverage measured", "coverage gaps").map(Right(_))
    )

  test("whether a check passed is worked out from its numbers, whatever the stored report says"):
    val stored =
      Json.obj("check" -> "full days".asJson, "days" -> 1.asJson, "atLeast" -> 3.asJson, "passed" -> true.asJson)

    assertEquals(stored.as[SignOffCheck].map(_.passed), Right(false))
