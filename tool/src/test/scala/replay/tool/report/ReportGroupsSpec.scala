package replay.tool.report

import munit.FunSuite
import replay.domain.{Reason, ReasonKind}
import replay.tool.report.Fixtures.*

class ReportGroupsSpec extends FunSuite:

  private val later = midnight.next

  private def group(reason: Reason, runs: Long) = GroupRuns(reason, runs, midnight, midnight)

  private def groupsOf(limit: Int)(largestFirst: GroupRuns*): List[GroupRuns] =
    largestFirst.foldLeft(ReportGroups.upTo(limit))(_.add(_)).largestFirst

  test("groups are in order of run count, largest first"):
    val groups = groupsOf(limit = 10)(group(statusChanged, 30), group(renamed, 20), group(fraudScreen, 10))

    assertEquals(groups.map(_.runs), List(30L, 20L, 10L))

  test("groups with the same run count are in order of their reason: kind, then detail"):
    val groups = List(group(fraudScreen, 5), group(totalChanged, 5), group(statusChanged, 5), group(renamed, 5))

    assertEquals(
      groups.sorted(GroupRuns.largestFirst).map(_.reason),
      List(renamed, statusChanged, totalChanged, fraudScreen)
    )

  test("the groups past the limit are counted into one other group per reason kind"):
    val groups = groupsOf(limit = 1)(
      group(statusChanged, 30),
      group(totalChanged, 20),
      group(fraudScreen, 10),
      group(Reason(ReasonKind.Difference, "state:/summary"), 5)
    )

    assertEquals(
      groups.map(group => group.reason -> group.runs),
      List(
        statusChanged -> 30L,
        Reason.other(ReasonKind.Difference) -> 25L,
        Reason.other(ReasonKind.UnrecordedCall) -> 10L
      )
    )

  test("the groups still add up to every run after the limit was reached"):
    val all = (1 to 50).map(n => group(Reason(ReasonKind.Difference, s"state:/field$n"), 100 - n))

    assertEquals(groupsOf(limit = 7)(all*).map(_.runs).sum, all.map(_.runs).sum)

  test("an other group spans the hours of every group counted into it"):
    val groups = groupsOf(limit = 0)(
      GroupRuns(statusChanged, 2, midnight, midnight),
      GroupRuns(totalChanged, 1, later, later.next)
    )

    assertEquals(groups, List(GroupRuns(Reason.other(ReasonKind.Difference), 3, midnight, later.next)))

  test("runs an hour already counted as other join the other group of the report"):
    val groups = groupsOf(limit = 1)(group(Reason.other(ReasonKind.Difference), 40), group(statusChanged, 30))

    assertEquals(groups.map(group => group.reason -> group.runs), List(Reason.other(ReasonKind.Difference) -> 70L))

  test("a report holds at most 200 groups before the rest is counted as other"):
    assertEquals(ReportGroups.MaxGroups, 200)
