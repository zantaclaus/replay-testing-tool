package replay.mockdata

import munit.FunSuite
import replay.domain.{Reason, ReasonKind, Verdict}
import replay.mockdata.PlantedChange.*
import replay.mockdata.SampleHandler.{AllocateOrder, ReleaseOrder}
import replay.mockdata.SampleImage.{V1, V2, V2Approved}

class OracleSpec extends FunSuite:

  private def allocate(image: SampleImage, planted: Planted): Option[Reason] =
    Oracle.reason(SampleReplay(image, AllocateOrder), planted)

  private def ofChanges(image: SampleImage, changes: PlantedChange*): Option[Reason] =
    allocate(image, Planted.Allocation(changes.toSet))

  private def difference(paths: String): Option[Reason] = Some(Reason(ReasonKind.Difference, paths))
  private def approvedRules(patterns: String): Option[Reason] = Some(Reason(ReasonKind.ApprovedRules, patterns))
  private def unrecordedCall(call: String): Option[Reason] = Some(Reason(ReasonKind.UnrecordedCall, call))

  test("v1 calls every clean run a Match, whatever change of v2 it would trigger"):
    assertEquals(ofChanges(V1, Rename, Rounding, Fraud, Bug), None)

  test("v2 calls a run that triggers nothing a Match"):
    assertEquals(ofChanges(V2), None)

  test("the rename alone is an Expected mismatch under the two approved rules"):
    val reason = ofChanges(V2, Rename)

    assertEquals(reason, approvedRules("state:/lines/*/warehouse, state:/lines/*/warehouseId"))
    assertEquals(reason.map(_.verdict), Some(Verdict.ExpectedMismatch))

  test("the rounding is a Mismatch in v2, named by the one path no approved rule accepts"):
    val reason = ofChanges(V2, Rename, Rounding)

    assertEquals(reason, difference("state:/lines/*/total"))
    assertEquals(reason.map(_.verdict), Some(Verdict.Mismatch))

  test("the rounding is an Expected mismatch once its rule is approved"):
    assertEquals(
      ofChanges(V2Approved, Rename, Rounding),
      approvedRules("state:/lines/*/total, state:/lines/*/warehouse, state:/lines/*/warehouseId")
    )

  test("the bug is a Mismatch in both images of v2"):
    assertEquals(ofChanges(V2, Rename, Bug), difference("state:/lines/*/status"))
    assertEquals(ofChanges(V2Approved, Rename, Rounding, Bug), difference("state:/lines/*/status"))

  test("the bug and the rounding in one run form one group that names both paths, sorted"):
    assertEquals(ofChanges(V2, Rename, Rounding, Bug), difference("state:/lines/*/status, state:/lines/*/total"))

  test("the fraud call is an unrecorded call, whatever else the run would show"):
    assertEquals(ofChanges(V2, Fraud), unrecordedCall("fraud.screen"))
    assertEquals(ofChanges(V2Approved, Rename, Rounding, Fraud, Bug), unrecordedCall("fraud.screen"))

  for image <- SampleImage.values do
    test(s"${image.tag} cannot replay a run that is not a whole allocate-order run, for the first reason of the table"):
      assertEquals(allocate(image, Planted.Release), Some(Reason.taskTypeOutOfScope))
      assertEquals(allocate(image, Planted.ForeignTaskType), Some(Reason.taskTypeOutOfScope))
      assertEquals(allocate(image, Planted.UnknownState), Some(Reason.stateOutOfScope))
      assertEquals(allocate(image, Planted.NullColumn(PayloadColumn.Input)), Some(Reason.inputMissing))
      assertEquals(allocate(image, Planted.NullColumn(PayloadColumn.Calls)), Some(Reason.callsMissing))
      assertEquals(allocate(image, Planted.NullColumn(PayloadColumn.Output)), Some(Reason.outputMissing))
      assertEquals(allocate(image, Planted.MalformedInput), Some(Reason.badInput))
      assertEquals(allocate(image, Planted.DroppedCall(Calls.quotaReserve)), unrecordedCall("quota.reserve"))

    test(s"a release-order replay of ${image.tag} matches the release-order runs and has no other run in scope"):
      val replay = SampleReplay(image, ReleaseOrder)

      assertEquals(Oracle.reason(replay, Planted.Release), None)
      assertEquals(Oracle.reason(replay, Planted.Allocation(Set(Rename))), Some(Reason.taskTypeOutOfScope))
      assertEquals(Oracle.reason(replay, Planted.ForeignTaskType), Some(Reason.taskTypeOutOfScope))
      assertEquals(Oracle.reason(replay, Planted.NullColumn(PayloadColumn.Input)), Some(Reason.taskTypeOutOfScope))
