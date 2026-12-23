package replay.engine.compare

import munit.FunSuite
import replay.domain.{Difference, DifferenceKind, Path, Rule, RuleKind}
import replay.engine.fixture.Values.{approved, pattern, proposed, shown}

class RulesSpec extends FunSuite:

  private def at(pathText: String, kind: DifferenceKind): Difference = Difference(Path.parse(pathText).get, kind)

  private val everyKindAtTotal = DifferenceKind.values.toList.map(at("state:/total", _))

  private def leftAtTotal(rule: Rule): List[String] =
    new Rules(List(rule)).judge(everyKindAtTotal).left.map(_.kind.word)

  test("without rules every difference is left and none is explained"):
    val judgement = new Rules(Nil).judge(everyKindAtTotal)

    assertEquals(judgement.left, everyKindAtTotal)
    assertEquals(judgement.unexplained, everyKindAtTotal)
    assertEquals(judgement.applied, Nil)

  test("an approved ignore rule drops every kind of difference at its path"):
    assertEquals(leftAtTotal(approved(RuleKind.Ignore, "state:/total")), Nil)

  test("an approved presence rule drops changed and type, and leaves missing and added"):
    assertEquals(leftAtTotal(approved(RuleKind.Presence, "state:/total")), List("missing", "added"))

  test("an approved mask rule drops changed, and leaves missing, added and type"):
    assertEquals(leftAtTotal(approved(RuleKind.Mask, "state:/total")), List("missing", "added", "type"))

  test("an approved expected rule drops nothing"):
    assertEquals(leftAtTotal(approved(RuleKind.Expected, "state:/total")), List("missing", "added", "changed", "type"))

  test("an ignore rule also drops what is under its path"):
    val under = List(at("state:/audit/by/name", DifferenceKind.Changed), at("state:/audit", DifferenceKind.Added))

    assertEquals(new Rules(List(approved(RuleKind.Ignore, "state:/audit"))).judge(under).left, Nil)

  for kind <- List(RuleKind.Presence, RuleKind.Mask, RuleKind.Expected) do
    test(s"a ${kind.word} rule does not reach under its path"):
      val under = List(at("state:/audit/by", DifferenceKind.Changed))

      val judgement = new Rules(List(approved(kind, "state:/audit"))).judge(under)

      assertEquals(judgement.unexplained, under)
      assertEquals(judgement.applied, Nil)

  test("a rule leaves the differences at other paths alone"):
    val found = List(at("state:/total", DifferenceKind.Changed), at("state:/status", DifferenceKind.Changed))

    val judgement = new Rules(List(approved(RuleKind.Ignore, "state:/total"))).judge(found)

    assertEquals(shown(judgement.left), List("state:/status changed"))

  test("a pattern with a wildcard applies to every list item"):
    val found = List(at("state:/lines/*/total", DifferenceKind.Changed))

    assertEquals(new Rules(List(approved(RuleKind.Mask, "state:/lines/*/total"))).judge(found).left, Nil)

  test("a difference accepted by an approved expected rule is left, and explained"):
    val renamed = List(at("state:/warehouse", DifferenceKind.Missing), at("state:/warehouseId", DifferenceKind.Added))
    val rules = List(approved(RuleKind.Expected, "state:/warehouse"), approved(RuleKind.Expected, "state:/warehouseId"))

    val judgement = new Rules(rules).judge(renamed)

    assertEquals(judgement.left, renamed)
    assertEquals(judgement.unexplained, Nil)
    assertEquals(judgement.accepting, List(pattern("state:/warehouse"), pattern("state:/warehouseId")))

  test("a difference no expected rule accepts stays unexplained beside the accepted ones"):
    val found = List(at("state:/warehouse", DifferenceKind.Missing), at("state:/status", DifferenceKind.Changed))

    val judgement = new Rules(List(approved(RuleKind.Expected, "state:/warehouse"))).judge(found)

    assertEquals(shown(judgement.unexplained), List("state:/status changed"))
    assertEquals(judgement.accepting, List(pattern("state:/warehouse")))

  for kind <- RuleKind.values do
    test(s"a proposed ${kind.word} rule changes nothing and is counted as applied"):
      val found = List(at("state:/total", DifferenceKind.Changed))
      val rule = proposed(kind, "state:/total")

      val judgement = new Rules(List(rule)).judge(found)

      assertEquals(judgement.left, found)
      assertEquals(judgement.unexplained, found)
      assertEquals(judgement.accepting, Nil)
      assertEquals(judgement.applied, List(rule))

  test("a proposed rule is not counted where it would have nothing to do"):
    val added = List(at("state:/total", DifferenceKind.Added))

    assertEquals(new Rules(List(proposed(RuleKind.Mask, "state:/total"))).judge(added).applied, Nil)

  test("a proposed rule is counted against what the approved rules left"):
    val found = List(at("state:/total", DifferenceKind.Changed))
    val ignore = approved(RuleKind.Ignore, "state:/total")

    val judgement = new Rules(List(ignore, proposed(RuleKind.Expected, "state:/total"))).judge(found)

    assertEquals(judgement.applied, List(ignore))

  test("a rule that applied to several differences of a run is counted once"):
    val found =
      List(at("state:/lines/*/total", DifferenceKind.Changed), at("state:/lines/*/total", DifferenceKind.Type))
    val rule = approved(RuleKind.Ignore, "state:/lines/**")

    assertEquals(new Rules(List(rule)).judge(found).applied, List(rule))

  test("a rule that applied to no difference of a run is not counted"):
    val found = List(at("state:/status", DifferenceKind.Changed))
    val rules = List(approved(RuleKind.Ignore, "state:/total"), approved(RuleKind.Expected, "state:/total"))

    assertEquals(new Rules(rules).judge(found).applied, Nil)

  test("an approved expected rule is counted only for a difference that is still there"):
    val found = List(at("state:/total", DifferenceKind.Changed))
    val mask = approved(RuleKind.Mask, "state:/total")

    val judgement = new Rules(List(mask, approved(RuleKind.Expected, "state:/total"))).judge(found)

    assertEquals(judgement.applied, List(mask))

  test("when a call is matched, only approved ignore and mask rules drop differences of its request"):
    val changed = List("ignored", "masked", "present", "expected", "proposed").map: field =>
      at(s"call:quota.reserve:request/$field", DifferenceKind.Changed)
    val rules = List(
      approved(RuleKind.Ignore, "call:*.*:request/ignored"),
      approved(RuleKind.Mask, "call:quota.reserve:request/masked"),
      approved(RuleKind.Presence, "call:quota.reserve:request/present"),
      approved(RuleKind.Expected, "call:quota.reserve:request/expected"),
      proposed(RuleKind.Ignore, "call:quota.reserve:request/proposed")
    )

    assertEquals(
      shown(new Rules(rules).leftForMatching(changed)),
      List(
        "call:quota.reserve:request/expected changed",
        "call:quota.reserve:request/present changed",
        "call:quota.reserve:request/proposed changed"
      )
    )
