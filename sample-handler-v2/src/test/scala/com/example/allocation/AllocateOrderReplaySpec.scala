package com.example.allocation

import munit.FunSuite
import replay.adapter.{ReplayAdapter, Rule}
import replay.kit.RecordedCallList
import replay.kit.RecordedCallList.Call

import java.util.ServiceLoader
import scala.jdk.CollectionConverters._

class AllocateOrderReplaySpec extends FunSuite {

  private val recordedInput =
    """{"orderId":"order-1","member":{"id":"member-1","tier":"GOLD"},"shippingRegion":"TH-CENTRAL",""" +
      """"lines":[{"sku":"TEA","quantity":3}]}"""

  private val inStock = Call("inventory", "lookup", """{"warehouse":"BKK-1","available":8}""")
  private val granted = Call("quota", "reserve", """{"decision":"GRANTED","units":3}""")
  private val priced = Call("pricing", "quote", """{"prices":[{"sku":"TEA","unitPrice":12.50}]}""")

  private val expectedOutput =
    """{"orderId":"order-1","state":"ALLOCATED","lines":[{"sku":"TEA","status":"ALLOCATED","warehouseId":"BKK-1",""" +
      """"quantity":3,"backordered":0,"unitPrice":12.50,"discount":0.05,"total":35.62}],""" +
      """"summary":{"unitsAsked":3,"unitsAllocated":3,"unitsBackordered":0}}"""

  private val adapter = new AllocateOrderReplay

  test("an order with stock, quota and a price is allocated, and every listed call is asked") {
    val calls = RecordedCallList.of(inStock, granted, priced)

    val output = adapter.replay(adapter.input(recordedInput), calls)

    assertEquals((output, calls.neverAsked), (expectedOutput, Nil))
  }

  test("each request reaches the recording as JSON, under the names production recorded") {
    val calls = RecordedCallList.of(inStock, granted, priced)

    adapter.replay(adapter.input(recordedInput), calls)

    assertEquals(
      calls.asked.map { asked =>
        val request = asked.request.replaceAll(""""traceId":"[^"]+"""", """"traceId":"<generated>"""")
        s"${asked.service}.${asked.operation}" -> request
      },
      List(
        "inventory.lookup" -> """{"traceId":"<generated>","sku":"TEA","region":"TH-CENTRAL"}""",
        "quota.reserve" -> """{"traceId":"<generated>","memberId":"member-1","units":3}""",
        "pricing.quote" -> """{"traceId":"<generated>","region":"TH-CENTRAL","skus":["TEA"]}"""
      )
    )
  }

  test("a line that got nothing is written without a warehouse") {
    val nothingInStock = inStock.copy(response = """{"warehouse":"BKK-1","available":0}""")

    val output = adapter.replay(adapter.input(recordedInput), RecordedCallList.of(nothingInStock, granted, priced))

    assert(!output.contains("warehouseId"))
  }

  test("an input that is not an order is refused") {
    intercept[io.circe.Error](adapter.input("""{"orderId":"order-1","lines":"none"}"""))
  }

  test("an order over the screening threshold asks the recording for fraud.screen") {
    val costly = priced.copy(response = """{"prices":[{"sku":"TEA","unitPrice":2500.00}]}""")
    val calls = RecordedCallList.of(inStock, granted, costly, Call("fraud", "screen", """{"decision":"CLEAR"}"""))

    adapter.replay(adapter.input(recordedInput), calls)

    assertEquals(calls.asked.map(asked => s"${asked.service}.${asked.operation}").last, "fraud.screen")
  }

  test("the rename is approved as expected, and the half-even total is only proposed") {
    assertEquals(
      adapter.rules().asScala.toList.filter(_.kind == Rule.Kind.EXPECTED).map(rule => rule.pattern -> rule.approved),
      List("state:/lines/*/warehouse" -> true, "state:/lines/*/warehouseId" -> true, "state:/lines/*/total" -> false)
    )
  }

  test("the image registers both of its handlers") {
    val handlers = ServiceLoader.load(classOf[ReplayAdapter[_]]).asScala.map(_.handler()).toList

    assertEquals(handlers, List("allocate-order", "release-order"))
  }
}
