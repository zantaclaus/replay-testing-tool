package replay.tool.coverage

import munit.FunSuite
import replay.tool.report.{Coverage, CoverageFile, Gap, GapKind, LineCounts, LineRange}

class LongestGapSpec extends FunSuite:

  private def measured(gaps: List[Gap]*): Coverage =
    val files = gaps.toList.zipWithIndex.map: (gaps, index) =>
      CoverageFile(s"com/example/File$index.scala", LineCounts(0, 0, 0), gaps, coveredLines = Nil, sourceSkipped = None)
    Coverage.Measured(LineCounts(0, 0, 0), classes = files.size, files, skippedSources = Nil)

  test("the longest gap is the most lines in one gap of any file, missed or partly covered"):
    val coverage = measured(
      List(Gap(LineRange(3, 4), GapKind.Missed), Gap(LineRange(10, 10), GapKind.PartlyCovered)),
      List(Gap(LineRange(20, 24), GapKind.PartlyCovered), Gap(LineRange(30, 32), GapKind.Missed))
    )

    assertEquals(LongestGap.of(coverage), Some(5))

  test("measured coverage without a gap has a longest gap of no lines"):
    assertEquals(LongestGap.of(measured(Nil)), Some(0))

  test("coverage that was off or not measured has no longest gap"):
    assertEquals(LongestGap.of(Coverage.Off), None)
    assertEquals(LongestGap.of(Coverage.NotMeasured), None)
