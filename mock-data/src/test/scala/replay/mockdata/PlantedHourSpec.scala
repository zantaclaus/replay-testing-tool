package replay.mockdata

import io.circe.{Decoder, Json}
import io.circe.parser.parse
import io.circe.syntax.*
import munit.FunSuite
import replay.mockdata.Fixtures.*
import replay.mockdata.PlantedChange.*

class PlantedHourSpec extends FunSuite:

  /** Ten runs, small enough to count by hand. */
  private val planted = List[Planted](
    Planted.Allocation(Set.empty),
    Planted.Allocation(Set(Rename)),
    Planted.Allocation(Set(Rename)),
    Planted.Allocation(Set(Rename, Rounding)),
    Planted.Allocation(Set(Rename, Bug)),
    Planted.Allocation(Set(Rename, Rounding, Fraud)),
    Planted.Release,
    Planted.ForeignTaskType,
    Planted.NullColumn(PayloadColumn.Calls),
    Planted.DroppedCall(Calls.pricingQuote)
  )

  private val hour = planted.foldLeft(PlantedHour.empty(afternoon))(_ + _)
  private val json = hour.asJson

  private final case class Expectation(image: String, handler: String, outcomes: Json) derives Decoder

  private val expectations = json.hcursor.get[List[Expectation]]("expected").toTry.get

  private def expected(image: String, handler: String): Json =
    expectations.find(replay => replay.image == image && replay.handler == handler).get.outcomes

  private def outcomes(lines: String*): Json = parse(lines.mkString("[", ",", "]")).toTry.get

  test("an hour counts its runs, and each under the name of what was planted in it"):
    assertEquals(json.hcursor.get[String]("hour"), Right("2026120113"))
    assertEquals(json.hcursor.get[Long]("runs"), Right(10L))
    assertEquals(
      json.hcursor.downField("planted").focus,
      parse(
        """{"clean":6,"dropped-call:pricing.quote":1,"foreign-task-type":1,"null-column:calls":1,"release-order":1}"""
      ).toOption
    )

  test("an hour counts the clean runs that trigger each change of v2, a run under every change it triggers"):
    assertEquals(
      json.hcursor.downField("changes").focus,
      parse("""{"rename":5,"rounding":2,"fraud":1,"bug":1}""").toOption
    )

  test("a replay of v1 matches the clean runs and groups the others by why they could not be replayed"):
    assertEquals(
      expected("v1", "allocate-order"),
      outcomes(
        """{"verdict":"match","runs":6}""",
        """{"verdict":"couldn't replay","reason":{"kind":"out of scope","detail":"task type"},"runs":2}""",
        """{"verdict":"couldn't replay","reason":{"kind":"missing data","detail":"calls"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"unrecorded call","detail":"pricing.quote"},"runs":1}"""
      )
    )

  test("a replay of v2 has a group for each planted change and one for each kind of unrecorded call"):
    assertEquals(
      expected("v2", "allocate-order"),
      outcomes(
        """{"verdict":"match","runs":1}""",
        """{"verdict":"couldn't replay","reason":{"kind":"out of scope","detail":"task type"},"runs":2}""",
        """{"verdict":"expected mismatch","reason":{"kind":"approved rules","detail":"state:/lines/*/warehouse, state:/lines/*/warehouseId"},"runs":2}""",
        """{"verdict":"couldn't replay","reason":{"kind":"missing data","detail":"calls"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"unrecorded call","detail":"fraud.screen"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"unrecorded call","detail":"pricing.quote"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"difference","detail":"state:/lines/*/status"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"difference","detail":"state:/lines/*/total"},"runs":1}"""
      )
    )

  test("approving the rounding rule moves its group from Mismatch to Expected mismatch and leaves the others"):
    assertEquals(
      expected("v2-approved", "allocate-order"),
      outcomes(
        """{"verdict":"match","runs":1}""",
        """{"verdict":"couldn't replay","reason":{"kind":"out of scope","detail":"task type"},"runs":2}""",
        """{"verdict":"expected mismatch","reason":{"kind":"approved rules","detail":"state:/lines/*/warehouse, state:/lines/*/warehouseId"},"runs":2}""",
        """{"verdict":"couldn't replay","reason":{"kind":"missing data","detail":"calls"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"unrecorded call","detail":"fraud.screen"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"unrecorded call","detail":"pricing.quote"},"runs":1}""",
        """{"verdict":"mismatch","reason":{"kind":"difference","detail":"state:/lines/*/status"},"runs":1}""",
        """{"verdict":"expected mismatch","reason":{"kind":"approved rules","detail":"state:/lines/*/total, state:/lines/*/warehouse, state:/lines/*/warehouseId"},"runs":1}"""
      )
    )

  test("a release-order replay matches the one release-order run and has the nine others out of scope"):
    assertEquals(
      expected("v2", "release-order"),
      outcomes(
        """{"verdict":"match","runs":1}""",
        """{"verdict":"couldn't replay","reason":{"kind":"out of scope","detail":"task type"},"runs":9}"""
      )
    )

  test("every replay's outcomes add up to the runs of the hour"):
    assert(hour.expected.values.forall(_.values.sum == hour.runs))

  test("the planted file names the seed, the peak and the rates that made it"):
    val file = PlantedFile(seed, peak, Mix.default, List(hour)).asJson

    assertEquals(file.hcursor.get[Long]("seed"), Right(42L))
    assertEquals(file.hcursor.get[Int]("peak"), Right(400))
    assertEquals(file.hcursor.downField("rates").get[Double]("release-order"), Right(0.02))
    assertEquals(file.hcursor.downField("hours").values.map(_.size), Some(1))
