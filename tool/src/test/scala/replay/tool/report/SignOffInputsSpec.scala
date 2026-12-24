package replay.tool.report

import munit.FunSuite
import replay.domain.{Hour, VerdictCounts}
import replay.tool.queue.HourStatus
import replay.tool.replays.Totals
import replay.tool.report.Fixtures.*
import replay.tool.report.SignOffCheck.*

class SignOffInputsSpec extends FunSuite:

  private val clean = Totals(VerdictCounts(matched = 1000, 0, 0, 0, 0))

  private def ended(hours: List[Hour], status: HourStatus = HourStatus.Finished): List[ReportHour] =
    hours.map(ReportHour(_, status, None, attempts = 1, clean, None, None, None))

  private val threeDays = ended(hoursFrom(midnight, 72))

  private def gap(first: Int, last: Int, kind: GapKind = GapKind.Missed) = Gap(LineRange(first, last), kind)

  private def file(name: String, gaps: Gap*): CoverageFile =
    CoverageFile(s"com/example/$name.scala", LineCounts(10, 0, 0), gaps.toList, coveredLines = Nil, None)

  private def measured(files: CoverageFile*): Coverage =
    Coverage.Measured(LineCounts(10, 0, 0), classes = files.size, files.toList, Nil)

  private def failing(signOff: SignOff): List[SignOffCheck] = signOff.checks.filterNot(_.passed)

  test("three full days without errors and with coverage without gaps are ready to sign off"):
    assert(SignOff.of(threeDays, clean, measured(), thresholds).ready)

  test("the checks are every hour finished, error share, full days, coverage measured and coverage gaps"):
    assertEquals(
      SignOff.of(threeDays, clean, measured(file("Allocator", gap(4, 9))), thresholds).checks,
      List(
        EveryHourFinished(finished = 72, total = 72),
        ErrorShare(share = 0.0, atMost = 0.01),
        FullDays(days = 3, atLeast = 3),
        CoverageMeasured(measured = true),
        CoverageGaps(longestGap = Some(6), atMost = 20)
      )
    )

  test("an hour that failed fails every hour finished"):
    val hours = threeDays ++ ended(List(hour("2026121100")), HourStatus.Failed)

    assertEquals(failing(SignOff.of(hours, clean, measured(), thresholds)), List(EveryHourFinished(72, 73)))

  test("an hour that was stopped fails every hour finished"):
    val hours = threeDays ++ ended(List(hour("2026121100")), HourStatus.Stopped)

    assertEquals(failing(SignOff.of(hours, clean, measured(), thresholds)), List(EveryHourFinished(72, 73)))

  test("replay errors over the threshold fail the error share"):
    val totals = Totals(VerdictCounts(matched = 980, 0, 0, couldNotReplay = 20, replayErrors = 20))

    assertEquals(failing(SignOff.of(threeDays, totals, measured(), thresholds)), List(ErrorShare(0.02, 0.01)))

  test("a day counts as full only when all of its 24 hours finished"):
    val hours = ended(hoursFrom(midnight, 23)) ++ ended(List(hour("2026120823")), HourStatus.Failed)

    assertEquals(
      failing(SignOff.of(hours, clean, measured(), thresholds)),
      List(EveryHourFinished(23, 24), FullDays(0, 3))
    )

  test("24 hours that start at noon cross midnight in Asia/Bangkok and make no full day"):
    val noonToNoon = ended(hoursFrom(hour("2026120812"), 24))

    assertEquals(failing(SignOff.of(noonToNoon, clean, measured(), thresholds)), List(FullDays(0, 3)))

  test("36 hours from noon hold one full day: the date whose midnight to midnight they cover"):
    val hours = ended(hoursFrom(hour("2026120812"), 36))

    assertEquals(failing(SignOff.of(hours, clean, measured(), thresholds)), List(FullDays(1, 3)))

  test("coverage that is off fails coverage measured and coverage gaps"):
    assertEquals(
      failing(SignOff.of(threeDays, clean, Coverage.Off, thresholds)),
      List(CoverageMeasured(false), CoverageGaps(None, 20))
    )

  test("coverage that was not measured fails coverage measured and coverage gaps"):
    assertEquals(
      failing(SignOff.of(threeDays, clean, Coverage.NotMeasured, thresholds)),
      List(CoverageMeasured(false), CoverageGaps(None, 20))
    )

  test("the longest gap of any file, missed or partly covered, is held against the threshold"):
    val coverage = measured(file("Allocator", gap(1, 5)), file("Lines", gap(10, 30, GapKind.PartlyCovered)))

    assertEquals(failing(SignOff.of(threeDays, clean, coverage, thresholds)), List(CoverageGaps(Some(21), 20)))

  test("zero full days asked for lets a replay of three hours be ready"):
    val threeHours = ended(hoursFrom(midnight, 3))

    assert(SignOff.of(threeHours, clean, measured(), thresholds.copy(minFullDays = 0)).ready)
