package com.example.release

import munit.FunSuite

class ReleaseOrderHandlerSpec extends FunSuite {

  private val order = ReleaseOrder("order-1", List(HeldLine("TEA", "BKK-1", 4), HeldLine("CUP", "BKK-2", 2)))

  test("an order whose every held unit goes back to stock is RELEASED") {
    val release = new ReleaseOrderHandler(request => ReleaseReceipt(request.quantity)).handle(order)

    assertEquals(release.state, ReleaseState.Released)
    assertEquals(release.lines, List(ReleasedLine("TEA", 4, 0), ReleasedLine("CUP", 2, 0)))
  }

  test("an order with a unit the warehouse did not take back is PARTIALLY_RELEASED") {
    val release = new ReleaseOrderHandler(request => ReleaseReceipt(request.quantity min 3)).handle(order)

    assertEquals(release.state, ReleaseState.PartiallyReleased)
    assertEquals(release.lines, List(ReleasedLine("TEA", 3, 1), ReleasedLine("CUP", 2, 0)))
  }
}
