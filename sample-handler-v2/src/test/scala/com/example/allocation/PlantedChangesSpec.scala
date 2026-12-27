package com.example.allocation

import com.example.allocation.Shop._
import io.circe.syntax._
import munit.FunSuite

/** The four deliberate differences from v1 that a replay of v2 has to find. The last one is a bug, kept on purpose. */
class PlantedChangesSpec extends FunSuite {

  test("an allocated line names its warehouse as warehouseId, no longer as warehouse") {
    val allocation = new Shop(stock = Map("TEA" -> 9)).allocate(order(line("TEA", 4)))

    val written = allocation.lines.head.asJsonObject
    assertEquals(written("warehouseId"), Some(warehouse.asJson))
    assertEquals(written("warehouse"), None)
  }

  test("a line total of exactly half a cent is rounded to the even cent, where v1 rounded up") {
    val shop = new Shop(stock = Map("TEA" -> 9), prices = Map("TEA" -> BigDecimal("12.50")))

    val allocation = shop.allocate(orderOf(MemberTier.Gold, line("TEA", 3)))

    assertEquals(allocation.lines.map(_.total), List(BigDecimal("35.62")))
  }

  test("an order worth more than 5,000.00 makes a call v1 never made, fraud.screen") {
    val shop = new Shop(stock = Map("TEA" -> 9), prices = Map("TEA" -> BigDecimal("2500.01")))

    shop.allocate(order(line("TEA", 2)))

    assertEquals(shop.fraudScreenings.size, 1)
  }

  test("a line that asks for exactly the stock there is gets all of it but is called back-ordered") {
    val allocation = new Shop(stock = Map("TEA" -> 4)).allocate(order(line("TEA", 4)))

    assertEquals(
      allocation.lines,
      List(LineState("TEA", LineStatus.Backordered, Some(warehouse), 4, 0, listPrice, 0, BigDecimal("40.00")))
    )
    assertEquals(allocation.state, OrderState.Allocated)
  }
}
