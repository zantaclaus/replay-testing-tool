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
      val refused = intercept[InvalidRule](Rule.ignore(pattern).approved(why))

      assert(refused.getMessage.startsWith(s"not a rule pattern: $pattern ("), refused.getMessage)

  test("a refused pattern is told the forms a pattern has, and how a list index is written"):
    val refused = intercept[InvalidRule](Rule.ignore("state:/lines/0/total").approved(why))

    assertEquals(
      refused.getMessage,
      "not a rule pattern: state:/lines/0/total (a pattern is state:/a/*/b, call:<service>.<operation>:request/a/*/b" +
        " or call:<service>.<operation>; a list index is written *)"
    )

  test("a pattern that names what looks like an id is refused, and told to write * there"):
    val refused = intercept[InvalidRule](Rule.ignore("state:/member/address-line-1").approved(why))

    assertEquals(
      refused.getMessage,
      "not a rule pattern: state:/member/address-line-1 (address-line-1 looks like an id, which a path shows as *:" +
        " write * in its place)"
    )

  test("a rule without a reason is refused"):
    val refused = intercept[InvalidRule](Rule.ignore("state:/summary").approved("  "))

    assertEquals(
      refused.getMessage,
      "the rule on state:/summary needs a reason: say why in approved(...) or proposed(...)"
    )

  test("a rule whose reason is null is refused like one without a reason"):
    val refused = intercept[InvalidRule](Rule.ignore("state:/summary").proposed(null))

    assertEquals(
      refused.getMessage,
      "the rule on state:/summary needs a reason: say why in approved(...) or proposed(...)"
    )

  test("a rule made with a null kind is refused, and told the factories that give it one"):
    val refused = intercept[InvalidRule](Rule(null, "state:/summary", true, why))

    assertEquals(
      refused.getMessage,
      "a rule needs a kind: make it with Rule.ignore, Rule.presence, Rule.mask or Rule.expected"
    )

  test("a rule made with a null pattern is refused, and told the forms a pattern has"):
    val refused = intercept[InvalidRule](Rule.ignore(null).approved(why))

    assertEquals(
      refused.getMessage,
      "a rule needs a pattern (a pattern is state:/a/*/b, call:<service>.<operation>:request/a/*/b" +
        " or call:<service>.<operation>; a list index is written *)"
    )
