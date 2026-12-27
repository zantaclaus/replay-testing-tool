package replay.tool.report

import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.{Reason, VerdictCounts}
import replay.tool.vocabulary.Totals

class ReportJsonSpec extends FunSuite:

  private val midnight = hour("2026120800")

  test("coverage that is off or not measured is written as its status alone"):
    assertEquals((Coverage.Off: Coverage).asJson, Json.obj("status" -> "off".asJson))
    assertEquals((Coverage.NotMeasured: Coverage).asJson, Json.obj("status" -> "not measured".asJson))

  test("measured coverage is written with status measured"):
    val measured: Coverage = Coverage.Measured(LineCounts(covered = 9, partlyCovered = 1, missed = 2), 1, Nil, Nil)

    assertEquals(measured.asJson.hcursor.get[String]("status"), Right("measured"))

  test("a group is written with the verdict its reason decides"):
    val group = Group(Reason.badInput, runs = 10, share = 0.001, midnight, midnight, examples = Nil, differences = None)

    assertEquals(group.asJson.hcursor.get[String]("verdict"), Right("couldn't replay"))

  test("totals are written with the sum of the verdicts and the error share"):
    val totals =
      Totals(VerdictCounts(matched = 90, expectedMismatch = 4, mismatch = 2, couldNotReplay = 4, replayErrors = 1))

    assertEquals(totals.asJson.hcursor.get[Long]("runs"), Right(100L))
    assertEquals(totals.asJson.hcursor.get[Double]("errorShare"), Right(0.01))
