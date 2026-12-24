package replay.tool.report

import munit.FunSuite

class CoverageFileSpec extends FunSuite:

  private def missed(first: Int, last: Int) = Gap(LineRange(first, last), GapKind.Missed)
  private def partlyCovered(line: Int) = Gap(LineRange(line, line), GapKind.PartlyCovered)

  private def file(gaps: List[Gap], covered: LineRange*): CoverageFile =
    CoverageFile("com/example/Allocator.scala", LineCounts(0, 0, 0), gaps, covered.toList, sourceSkipped = None)

  test("a file whose every line ran has a longest gap of no lines"):
    assertEquals(file(Nil, LineRange(1, 40)).longestGap, 0)

  test("the longest gap of a file is the most lines in one stretch that did not fully run"):
    val gaps = List(missed(3, 4), missed(10, 14), missed(30, 32))

    assertEquals(file(gaps, LineRange(5, 9), LineRange(15, 29)).longestGap, 5)

  test("gaps with only lines without code between them are one stretch, from its first line to its last"):
    val aroundAComment = List(missed(10, 12), missed(15, 20))

    assertEquals(file(aroundAComment, LineRange(1, 9)).longestGap, 11)

  test("a missed line next to a partly covered one is one stretch"):
    assertEquals(file(List(partlyCovered(7), missed(8, 9))).longestGap, 3)

  test("a covered line between two gaps keeps them apart"):
    val aroundACoveredLine = List(missed(10, 12), missed(15, 20))

    assertEquals(file(aroundACoveredLine, LineRange(13, 13)).longestGap, 6)
