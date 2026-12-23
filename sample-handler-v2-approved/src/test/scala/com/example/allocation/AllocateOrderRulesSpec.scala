package com.example.allocation

import java.util.ServiceLoader

import scala.jdk.CollectionConverters.*

import munit.FunSuite
import replay.adapter.{ReplayAdapter, Rule}

class AllocateOrderRulesSpec extends FunSuite:

  test("the rename and the half-even total are both approved as expected"):
    assertEquals(
      AllocateOrderReplay().rules.asScala.toList
        .filter(_.kind == Rule.Kind.EXPECTED)
        .map(rule => rule.pattern -> rule.approved),
      List("state:/lines/*/warehouse" -> true, "state:/lines/*/warehouseId" -> true, "state:/lines/*/total" -> true)
    )

  test("the image holds the handlers of v2"):
    val handlers = ServiceLoader.load(classOf[ReplayAdapter[?]]).asScala.map(_.handler).toList

    assertEquals(handlers, List("allocate-order", "release-order"))

  test("the code is v2's: a half cent is rounded to the even cent"):
    val handler = AllocateOrderHandler(
      inventory = _ => StockLevel("BKK-1", 9),
      quota = request => QuotaReservation(QuotaDecision.Granted, request.units),
      pricing = request => PriceQuote(request.skus.map(SkuPrice(_, BigDecimal("12.50")))),
      fraud = _ => FraudVerdict(FraudDecision.Clear)
    )

    val allocation =
      handler.handle(Order("order-1", Member("member-1", MemberTier.Gold), "TH-CENTRAL", List(OrderLine("TEA", 3))))

    assertEquals(allocation.lines.map(_.total), List(BigDecimal("35.62")))
