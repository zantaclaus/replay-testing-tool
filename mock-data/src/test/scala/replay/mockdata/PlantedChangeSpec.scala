package replay.mockdata

import io.circe.Json
import io.circe.syntax.*
import munit.FunSuite
import replay.mockdata.PlantedChange.*

import scala.math.BigDecimal.RoundingMode

class PlantedChangeSpec extends FunSuite:

  private val plenty = 500

  /** An order of one line as v1 would write it, and what `inventory.lookup` answered for it. */
  private def triggeredBy(
      asked: Int,
      available: Int = plenty,
      status: String = "ALLOCATED",
      unitPrice: String = "10.00",
      discount: String = "0"
  ): Set[PlantedChange] =
    val quantity = if status == "REJECTED" then 0 else asked.min(available)
    val total = (BigDecimal(unitPrice) * quantity * (1 - BigDecimal(discount))).setScale(2, RoundingMode.HALF_UP)
    val line = Json.obj(
      "sku" -> "TEA".asJson,
      "status" -> status.asJson,
      "quantity" -> quantity.asJson,
      "backordered" -> (if status == "BACKORDERED" then asked - quantity else 0).asJson,
      "unitPrice" -> BigDecimal(unitPrice).asJson,
      "discount" -> BigDecimal(discount).asJson,
      "total" -> total.asJson
    )
    PlantedChange.triggered(
      List(AskedLine("TEA", asked)),
      Map("TEA" -> Stock("BKK-1", available)),
      Json.obj("lines" -> List(line).asJson)
    )

  test("a line that got units shows the rename, because it names its warehouse"):
    assertEquals(triggeredBy(asked = 4), Set(Rename))

  test("an order whose lines got nothing shows no change at all"):
    assertEquals(triggeredBy(asked = 4, available = 0, status = "BACKORDERED"), Set.empty)
    assertEquals(triggeredBy(asked = 4, status = "REJECTED"), Set.empty)

  test("a total on a half cent after an even cent is rounded the other way"):
    // 12.50 x 3 x 0.95 = 35.625: 35.63 half-up, 35.62 half-even
    assertEquals(triggeredBy(asked = 3, unitPrice = "12.50", discount = "0.05"), Set(Rename, Rounding))

  test("a total on a half cent after an odd cent is rounded the same both ways"):
    // 12.50 x 1 x 0.95 = 11.875: 11.88 either way
    assertEquals(triggeredBy(asked = 1, unitPrice = "12.50", discount = "0.05"), Set(Rename))

  test("an order of more than 5000.00 is screened for fraud"):
    assertEquals(triggeredBy(asked = 5, unitPrice = "1000.01"), Set(Rename, Fraud))

  test("an order of exactly 5000.00 is not screened"):
    assertEquals(triggeredBy(asked = 5, unitPrice = "1000.00"), Set(Rename))

  test("the fraud threshold is met by the total as v2 rounds it, not as v1 recorded it"):
    // 1000.001 x 5 = 5000.005: v1 recorded 5000.01, v2 computes 5000.00
    assertEquals(triggeredBy(asked = 5, unitPrice = "1000.001"), Set(Rename, Rounding))

  test("a line that asked for exactly the stock there was runs into the bug"):
    assertEquals(triggeredBy(asked = 4, available = 4), Set(Rename, Bug))

  test("a line with one unit more in stock than it asked for does not"):
    assertEquals(triggeredBy(asked = 4, available = 5), Set(Rename))

  test("a line the quota rejected does not run into the bug, whatever the stock was"):
    assertEquals(triggeredBy(asked = 4, available = 4, status = "REJECTED"), Set.empty)
