package com.example.allocation

import com.example.allocation.Shop._
import munit.FunSuite

class AllocateOrderHandlerSpec extends FunSuite {

  test("a line with more stock than it asks for is allocated in full from the warehouse that holds it") {
    val allocation = new Shop(stock = Map("TEA" -> 9)).allocate(order(line("TEA", 4)))

    assertEquals(
      allocation.lines,
      List(LineState("TEA", LineStatus.Allocated, Some(warehouse), 4, 0, listPrice, 0, BigDecimal("40.00")))
    )
  }

  test("a line with less stock than it asks for gets what is there and the rest is back-ordered") {
    val allocation = new Shop(stock = Map("TEA" -> 3)).allocate(order(line("TEA", 4)))

    assertEquals(
      allocation.lines,
      List(LineState("TEA", LineStatus.Backordered, Some(warehouse), 3, 1, listPrice, 0, BigDecimal("30.00")))
    )
  }

  test("a line with no stock is back-ordered whole, from no warehouse and for no money") {
    val allocation = new Shop(stock = Map("TEA" -> 0)).allocate(order(line("TEA", 4)))

    assertEquals(
      allocation.lines,
      List(LineState("TEA", LineStatus.Backordered, None, 0, 4, listPrice, 0, BigDecimal("0.00")))
    )
  }

  test("stock is looked up once per line, in the order's shipping region") {
    val shop = new Shop()

    shop.allocate(order(line("TEA", 1), line("CUP", 1)))

    assertEquals(
      shop.stockQueries.map(query => (query.sku, query.region)).toList,
      List("TEA", "CUP").map(_ -> "TH-CENTRAL")
    )
  }

  test("the member's quota is asked once, for the units the stock can cover") {
    val shop = new Shop(stock = Map("TEA" -> 3, "CUP" -> 10))

    shop.allocate(order(line("TEA", 4), line("CUP", 2)))

    assertEquals(shop.quotaRequests.map(request => (request.memberId, request.units)).toList, List("member-1" -> 5))
  }

  test("a reduced quota is spent in line order and rejects the lines that no longer fit") {
    val shop = new Shop(stock = Map("TEA" -> 9, "CUP" -> 9, "POT" -> 9), quota = reducedTo(5))

    val allocation = shop.allocate(order(line("TEA", 3), line("CUP", 4), line("POT", 2)))

    assertEquals(
      allocation.lines.map(_.status),
      List(LineStatus.Allocated, LineStatus.Rejected, LineStatus.Allocated)
    )
    assertEquals(allocation.state, OrderState.PartiallyAllocated)
  }

  test("a rejected line gets nothing, from no warehouse, and nothing of it is back-ordered") {
    val allocation = new Shop(stock = Map("TEA" -> 9), quota = reducedTo(1)).allocate(order(line("TEA", 2)))

    assertEquals(
      allocation.lines,
      List(LineState("TEA", LineStatus.Rejected, None, 0, 0, listPrice, 0, BigDecimal("0.00")))
    )
  }

  test("a denied quota rejects every line and the order") {
    val allocation = new Shop(stock = Map("TEA" -> 9, "CUP" -> 0), quota = denied)
      .allocate(order(line("TEA", 2), line("CUP", 1)))

    assertEquals(allocation.lines.map(_.status), List(LineStatus.Rejected, LineStatus.Rejected))
    assertEquals(allocation.state, OrderState.Rejected)
  }

  test("prices are quoted once per order, for every sku on it") {
    val shop = new Shop()

    shop.allocate(order(line("TEA", 1), line("CUP", 1)))

    assertEquals(shop.priceRequests.map(_.skus).toList, List(List("TEA", "CUP")))
  }

  test("a line total is the unit price times the allocated quantity, less the discount") {
    val shop = new Shop(stock = Map("TEA" -> 12), prices = Map("TEA" -> BigDecimal("19.90")))

    val allocation = shop.allocate(orderOf(MemberTier.Silver, line("TEA", 20)))

    assertEquals(allocation.lines.map(_.discount), List(BigDecimal("0.07")))
    assertEquals(allocation.lines.map(_.total), List(BigDecimal("222.08")))
  }

  test("an order whose every unit is allocated is ALLOCATED") {
    val allocation = new Shop(stock = Map("TEA" -> 5, "CUP" -> 4)).allocate(order(line("TEA", 4), line("CUP", 1)))

    assertEquals(allocation.state, OrderState.Allocated)
    assertEquals(allocation.summary, AllocationSummary(unitsAsked = 5, unitsAllocated = 5, unitsBackordered = 0))
  }

  test("an order with some units allocated is PARTIALLY_ALLOCATED") {
    val allocation = new Shop(stock = Map("TEA" -> 5, "CUP" -> 1)).allocate(order(line("TEA", 4), line("CUP", 3)))

    assertEquals(allocation.state, OrderState.PartiallyAllocated)
    assertEquals(allocation.summary, AllocationSummary(unitsAsked = 7, unitsAllocated = 5, unitsBackordered = 2))
  }

  test("an order with nothing in stock is BACKORDERED") {
    val allocation = new Shop().allocate(order(line("TEA", 4), line("CUP", 3)))

    assertEquals(allocation.state, OrderState.Backordered)
    assertEquals(allocation.summary, AllocationSummary(unitsAsked = 7, unitsAllocated = 0, unitsBackordered = 7))
  }

  test("an order worth 5,000.00 or less is not screened for fraud") {
    val shop = new Shop(stock = Map("TEA" -> 9), prices = Map("TEA" -> BigDecimal("2500.00")))

    val allocation = shop.allocate(order(line("TEA", 2)))

    assertEquals(shop.fraudScreenings.toList, Nil)
    assertEquals(allocation.state, OrderState.Allocated)
  }

  test("an order worth more than 5,000.00 is screened once, with its total") {
    val shop = new Shop(stock = Map("TEA" -> 9), prices = Map("TEA" -> BigDecimal("2500.01")))

    val allocation = shop.allocate(order(line("TEA", 2)))

    assertEquals(
      shop.fraudScreenings.map(request => (request.orderId, request.memberId, request.total)).toList,
      List(("order-1", "member-1", BigDecimal("5000.02")))
    )
    assertEquals(allocation.state, OrderState.Allocated)
  }

  test("an order the screening holds is HELD, with its lines as allocated") {
    val shop =
      new Shop(stock = Map("TEA" -> 9), prices = Map("TEA" -> BigDecimal("2500.01")), fraud = FraudDecision.Hold)

    val allocation = shop.allocate(order(line("TEA", 2)))

    assertEquals(allocation.state, OrderState.Held)
    assertEquals(allocation.lines.map(_.status), List(LineStatus.Allocated))
  }

  test("every request carries a trace id of its own") {
    val shop = new Shop()

    shop.allocate(order(line("TEA", 1), line("CUP", 1)))

    val traceIds =
      shop.stockQueries.map(_.traceId) ++ shop.quotaRequests.map(_.traceId) ++ shop.priceRequests.map(_.traceId)
    assertEquals(traceIds.distinct.size, 4)
  }
}
