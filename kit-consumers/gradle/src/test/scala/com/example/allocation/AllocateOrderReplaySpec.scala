package com.example.allocation

import munit.FunSuite
import replay.adapter.ReplayAdapter
import replay.kit.RecordedCallList
import replay.kit.RecordedCallList.{Asked, Call}

import java.util.ServiceLoader
import scala.jdk.CollectionConverters._

class AllocateOrderReplaySpec extends FunSuite {

  private val recordedInput = """{"orderId":"order-1","sku":"TEA","quantity":3}"""

  private val adapter = new AllocateOrderReplay

  test("an order with stock is allocated, and the recording is asked for the stock of its SKU") {
    val calls = RecordedCallList.of(Call("inventory", "lookup", """{"warehouse":"BKK-1","available":8}"""))

    val output = adapter.replay(adapter.input(recordedInput), calls)

    assertEquals(
      (output, calls.asked),
      (
        """{"orderId":"order-1","state":"ALLOCATED","warehouse":"BKK-1","quantity":3,"missing":0}""",
        List(Asked("inventory", "lookup", """{"sku":"TEA"}"""))
      )
    )
  }

  test("an order for a SKU without stock is back-ordered, and the recording is asked for the incoming units") {
    val calls = RecordedCallList.of(Call("inventory", "lookup", "null"), Call("inventory", "incoming", "5"))

    val output = adapter.replay(adapter.input(recordedInput), calls)

    assertEquals(
      (output, calls.asked.last),
      (
        """{"orderId":"order-1","state":"BACKORDERED","warehouse":null,"quantity":0,"missing":3}""",
        Asked("inventory", "incoming", "\"TEA\"")
      )
    )
  }

  test("the image registers the handler") {
    val handlers = ServiceLoader.load(classOf[ReplayAdapter[_]]).asScala.map(_.handler()).toList

    assertEquals(handlers, List("allocate-order"))
  }
}
