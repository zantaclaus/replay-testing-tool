package replay.adapter

import munit.FunSuite

class RuleSpec extends FunSuite:

  private val why = "agreed with finance"

  test("an approved rule keeps its kind, pattern and reason"):
    val rule = Rule.expected("state:/lines/*/total").approved(why)

    assertEquals(rule, Rule(Rule.Kind.EXPECTED, "state:/lines/*/total", true, why))

  test("a proposed rule is not approved"):
    assert(!Rule.mask("state:/summary/reference").proposed(why).approved)

  test("each factory makes a rule of its own kind"):
    val pattern = "state:/summary"

    assertEquals(Rule.ignore(pattern).kind, Rule.Kind.IGNORE)
    assertEquals(Rule.presence(pattern).kind, Rule.Kind.PRESENCE)
    assertEquals(Rule.mask(pattern).kind, Rule.Kind.MASK)
    assertEquals(Rule.expected(pattern).kind, Rule.Kind.EXPECTED)

  for pattern <- RulePatterns.valid do
    test(s"the pattern $pattern is accepted"):
      assertEquals(Rule.ignore(pattern).approved(why).pattern, pattern)

  for pattern <- RulePatterns.invalid do
    test(s"the pattern '$pattern' is refused when the rule is made"):
      val refused = intercept[IllegalArgumentException](Rule.ignore(pattern).approved(why))

      assert(refused.getMessage.startsWith(s"not a rule pattern: $pattern ("), refused.getMessage)

  test("a refused pattern is told the forms a pattern has, and how a list index is written"):
    val refused = intercept[IllegalArgumentException](Rule.ignore("state:/lines/0/total").approved(why))

    assertEquals(
      refused.getMessage,
      "not a rule pattern: state:/lines/0/total (a pattern is state:/a/*/b, call:<service>.<operation>:request/a/*/b" +
        " or call:<service>.<operation>; a list index is written *)"
    )

  test("a rule without a reason is refused"):
    val refused = intercept[IllegalArgumentException](Rule.ignore("state:/summary").approved("  "))

    assertEquals(refused.getMessage, "the rule on state:/summary needs a reason")
