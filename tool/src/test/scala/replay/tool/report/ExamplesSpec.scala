package replay.tool.report

import munit.FunSuite
import replay.domain.{Position, Reason, ReasonKind}
import replay.tool.report.Fixtures.*

class ExamplesSpec extends FunSuite:

  private val later = midnight.next

  private def run(row: Long, reason: Reason) = StoredRun(Position(0, row), runId(midnight, row), reason)

  private def examplesOf(perGroup: Int, groups: GroupRuns*) = Examples.noneYet(groups.toList, perGroup)

  test("a group keeps its first runs, in the order they were read, up to the number asked for"):
    val group = GroupRuns(statusChanged, runs = 10, midnight, midnight)

    val examples =
      (0L to 4L).foldLeft(examplesOf(perGroup = 3, group))((sofar, row) => sofar.add(midnight, run(row, statusChanged)))

    assertEquals(examples.of(group).map(_.runId), List(0L, 1L, 2L).map(runId(midnight, _)))

  test("the first example of a group is the first run read for it"):
    val group = GroupRuns(statusChanged, runs = 10, midnight, later)

    val examples = examplesOf(perGroup = 3, group).add(later, run(7, statusChanged)).add(later, run(9, statusChanged))

    assertEquals(examples.firstOf(group), Some(RunPlace(later, Position(0, 7))))

  test("a run whose reason is not a group of the report is an example of the other group of its kind"):
    val other = GroupRuns(Reason.other(ReasonKind.Difference), runs = 10, midnight, midnight)

    val examples = examplesOf(perGroup = 3, other).add(midnight, run(4, totalChanged))

    assertEquals(examples.of(other), List(ExampleRun(midnight, runId(midnight, 4))))

  test("an hour is wanted while a group that has runs in it lacks examples"):
    val group = GroupRuns(statusChanged, runs = 10, midnight, later)

    assert(examplesOf(perGroup = 1, group).wants(midnight))
    assert(examplesOf(perGroup = 1, group).wants(later))

  test("an hour is not wanted once every group is full"):
    val group = GroupRuns(statusChanged, runs = 10, midnight, later)

    assert(!examplesOf(perGroup = 1, group).add(midnight, run(0, statusChanged)).wants(later))

  test("a group with fewer runs than the number asked for is full when it has them all"):
    val group = GroupRuns(statusChanged, runs = 1, midnight, later)

    assert(!examplesOf(perGroup = 3, group).add(midnight, run(0, statusChanged)).wants(later))

  test("an hour outside the hours of every group that lacks examples is not wanted"):
    val group = GroupRuns(statusChanged, runs = 10, midnight, midnight)

    assert(!examplesOf(perGroup = 3, group).wants(later))
