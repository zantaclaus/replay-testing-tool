package replay.domain

import munit.FunSuite
import replay.adapter.{Rule as AdapterRule, RulePatterns}
import replay.domain.Fixtures.{path, pattern}

import scala.util.Try

class RulePatternSpec extends FunSuite:

  private def matching(patternText: String)(pathTexts: String*)(using munit.Location): Unit =
    for pathText <- pathTexts do
      assert(pattern(patternText).matches(path(pathText)), s"$patternText should match $pathText")

  private def notMatching(patternText: String)(pathTexts: String*)(using munit.Location): Unit =
    for pathText <- pathTexts do
      assert(!pattern(patternText).matches(path(pathText)), s"$patternText should not match $pathText")

  test("a pattern of names matches exactly that path"):
    matching("state:/allocation/total")("state:/allocation/total")
    notMatching("state:/allocation/total")(
      "state:/allocation",
      "state:/allocation/total/cents",
      "state:/allocation/count"
    )

  test("* stands for exactly one segment"):
    matching("state:/lines/*/total")("state:/lines/*/total", "state:/lines/first/total")
    notMatching("state:/lines/*/total")("state:/lines/total", "state:/lines/*/price/total")

  test("a name in a pattern does not match a generalised segment"):
    notMatching("state:/lines/first/total")("state:/lines/*/total")

  test("** stands for any number of segments, also none"):
    matching("state:/lines/**/total")("state:/lines/total", "state:/lines/*/total", "state:/lines/*/price/total")
    notMatching("state:/lines/**/total")("state:/lines/*/total/cents", "state:/total")

  test("a pattern that ends in ** matches everything under its start, and the start itself"):
    matching("state:/summary/**")("state:/summary", "state:/summary/total", "state:/summary/tax/rate")
    notMatching("state:/summary/**")("state:/lines/*/total")

  test("state:/** matches every path in the output, the whole output included"):
    matching("state:/**")("state:/", "state:/total", "state:/lines/*/total")

  test("** may stand twice in one pattern"):
    matching("state:/**/price/**/cents")("state:/price/cents", "state:/lines/*/price/net/cents")
    notMatching("state:/**/price/**/cents")("state:/lines/*/cents")

  test("an output pattern matches no call and no request"):
    notMatching("state:/**")("call:quota.reserve", "call:quota.reserve:request/traceId")

  test("a request pattern matches the requests of the call it names"):
    matching("call:quota.reserve:request/traceId")("call:quota.reserve:request/traceId")
    notMatching("call:quota.reserve:request/traceId")(
      "call:quota.release:request/traceId",
      "call:pricing.reserve:request/traceId",
      "call:quota.reserve:request/amount",
      "call:quota.reserve",
      "state:/traceId"
    )

  test("* stands for any service or any operation"):
    matching("call:*.*:request/traceId")("call:quota.reserve:request/traceId", "call:pricing.quote:request/traceId")
    matching("call:quota.*:request/traceId")("call:quota.release:request/traceId")
    notMatching("call:quota.*:request/traceId")("call:pricing.quote:request/traceId")

  test("a call pattern matches the call, not its requests"):
    matching("call:quota.reserve")("call:quota.reserve")
    matching("call:*.*")("call:pricing.quote")
    notMatching("call:quota.reserve")("call:quota.release", "call:quota.reserve:request/traceId")

  test("a pattern covers the paths it matches and every path under them"):
    val summary = pattern("state:/summary")

    assert(summary.covers(path("state:/summary")))
    assert(summary.covers(path("state:/summary/tax/rate")))
    assert(!summary.covers(path("state:/lines/*/total")))
    assert(!summary.covers(path("state:/")))

  test("a pattern with * covers what is under each segment it stands for"):
    assert(pattern("state:/lines/*/price").covers(path("state:/lines/*/price/net/cents")))
    assert(!pattern("state:/lines/*/price").covers(path("state:/lines/*")))

  test("a request pattern covers what is under the request field"):
    assert(pattern("call:*.*:request/context").covers(path("call:quota.reserve:request/context/traceId")))
    assert(!pattern("call:*.*:request/context").covers(path("call:quota.reserve")))

  test("a call pattern covers only the call"):
    assert(pattern("call:quota.reserve").covers(path("call:quota.reserve")))
    assert(!pattern("call:quota.reserve").covers(path("call:quota.reserve:request/traceId")))

  for text <- RulePatterns.valid do
    test(s"the pattern $text reads back from its text"):
      assertEquals(RulePattern.parse(text).map(_.text), Some(text))

  for text <- RulePatterns.invalid do
    test(s"'$text' is not a rule pattern"):
      assertEquals(RulePattern.parse(text), None)

  test("the patterns an adapter may write are exactly the patterns that parse"):
    for text <- RulePatterns.valid ++ RulePatterns.invalid do
      val adapterAccepts = Try(AdapterRule.ignore(text).approved("agreed")).isSuccess

      assertEquals(RulePattern.parse(text).isDefined, adapterAccepts, text)

  test("patterns sort by their text"):
    val patterns = List(pattern("state:/total"), pattern("call:*.*"), pattern("state:/lines/**"))

    assertEquals(patterns.sorted.map(_.text), List("call:*.*", "state:/lines/**", "state:/total"))
