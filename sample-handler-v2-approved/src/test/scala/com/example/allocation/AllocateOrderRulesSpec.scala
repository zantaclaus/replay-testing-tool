package com.example.allocation

import munit.FunSuite
import replay.adapter.{ReplayAdapter, Rule}

import java.util.ServiceLoader
import scala.concurrent.{ExecutionContext, Future}
import scala.jdk.CollectionConverters._

class AllocateOrderRulesSpec extends FunSuite {

  test("the rename and the half-even total are both approved as expected") {
    assertEquals(
      new AllocateOrderReplay()
        .rules()
        .asScala
        .toList
        .filter(_.kind == Rule.Kind.EXPECTED)
        .map(rule => rule.pattern -> rule.approved),
      List("state:/lines/*/warehouse" -> true, "state:/lines/*/warehouseId" -> true, "state:/lines/*/total" -> true)
    )
  }

  test("the image holds the handlers of v2") {
    val handlers = ServiceLoader.load(classOf[ReplayAdapter[_]]).asScala.map(_.handler()).toList

    assertEquals(handlers, List("allocate-order", "release-order"))
  }

  test("the code is v2's: a half cent is rounded to the even cent") {
    val handler = new AllocateOrderHandler(
      inventory = _ => Future.successful(StockLevel("BKK-1", 9)),
      quota = request => Future.successful(QuotaReservation(QuotaDecision.Granted, request.units)),
      pricing = request => Future.successful(PriceQuote(request.skus.map(SkuPrice(_, BigDecimal("12.50"))))),
      fraud = _ => Future.successful(FraudVerdict(FraudDecision.Clear))
    )(ExecutionContext.parasitic)
    val order = Order("order-1", Member("member-1", MemberTier.Gold), "TH-CENTRAL", List(OrderLine("TEA", 3)))

    val allocation = handler.handle(order).value.get.get

    assertEquals(allocation.lines.map(_.total), List(BigDecimal("35.62")))
  }
}
