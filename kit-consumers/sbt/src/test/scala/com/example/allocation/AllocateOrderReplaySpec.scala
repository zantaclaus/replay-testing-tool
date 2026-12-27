package com.example.allocation

import munit.FunSuite
import replay.kit.RecordedCallList
import replay.kit.RecordedCallList.{Asked, Call}

class AllocateOrderReplaySpec extends FunSuite {

  private val recordedInput = """{"orderId":"order-1","sku":"TEA","quantity":3}"""
  private val inStock = Call("inventory", "lookup", """{"warehouse":"BKK-1","available":8}""")
  private val recordedOutput =
    """{"orderId":"order-1","state":"ALLOCATED","warehouse":"BKK-1","quantity":3,"backordered":0}"""

  private val adapter = new AllocateOrderReplay

  test("an order with stock is allocated, and the recording is asked for the stock of its SKU") {
    val calls = RecordedCallList.of(inStock)

    val output = adapter.replay(adapter.input(recordedInput), calls)

    assertEquals(
      (output, calls.asked, calls.neverAsked),
      (recordedOutput, List(Asked("inventory", "lookup", """{"sku":"TEA"}""")), Nil)
    )
  }
}
