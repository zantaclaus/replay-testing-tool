package com.example.release

import munit.FunSuite

class ReleaseOrderReplaySpec extends FunSuite:

  test("an order whose stock the warehouse takes back is released"):
    val adapter = ReleaseOrderReplay()
    val order = adapter.input("""{"orderId":"order-1","lines":[{"sku":"TEA","warehouse":"BKK-1","quantity":4}]}""")

    val output = adapter.replay(
      order,
      (service, operation, _) => Map("inventory.release" -> """{"released":4}""")(s"$service.$operation")
    )

    assertEquals(
      output,
      """{"orderId":"order-1","state":"RELEASED","lines":[{"sku":"TEA","released":4,"stillHeld":0}]}"""
    )
