package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.{changed, path}

class DifferencesSpec extends FunSuite:

  test("differences are sorted by path"):
    val differences = Differences.of(
      List(changed("state:/total"), changed("call:quota.reserve:request/amount"), changed("state:/lines/*/total"))
    )

    assertEquals(
      differences.kept.map(_.path.text),
      List("call:quota.reserve:request/amount", "state:/lines/*/total", "state:/total")
    )

  test("the same difference in two list items is counted once"):
    val inTwoLines = List(Path.state(List("lines", "0", "total")), Path.state(List("lines", "1", "total")))
      .map(Difference(_, DifferenceKind.Changed))

    assertEquals(Differences.of(inTwoLines), Differences.of(List(changed("state:/lines/*/total"))))
    assertEquals(Differences.of(inTwoLines).total, 1)

  test("two kinds of difference at one path are two differences, in the order missing, added, changed, type"):
    val total = path("state:/lines/*/total")
    val differences = Differences.of(DifferenceKind.values.toList.reverse.map(Difference(total, _)))

    assertEquals(differences.kept.map(_.kind.word), List("missing", "added", "changed", "type"))

  test("at most 20 differences are kept and all are counted"):
    val fields = (1 to 25).map(number => changed(f"state:/field$number%02d"))

    val differences = Differences.of(fields)

    assertEquals(differences.kept.map(_.path.text), (1 to 20).toList.map(number => f"state:/field$number%02d"))
    assertEquals(differences.total, 25)

  test("the differences found do not depend on the order they were found in"):
    val found = List(changed("state:/b"), changed("state:/a"), changed("state:/c"))

    assertEquals(Differences.of(found.reverse), Differences.of(found))

  test("a run without differences has none"):
    assertEquals(Differences.of(Nil), Differences.none)
