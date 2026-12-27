package com.example.allocation

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}

/** The four services behind the handler, answered from what a test says the shop has. */
final class Shop(
    stock: Map[String, Int] = Map.empty,
    prices: Map[String, BigDecimal] = Map.empty,
    quota: QuotaRequest => QuotaReservation = request => QuotaReservation(QuotaDecision.Granted, request.units),
    fraud: FraudDecision = FraudDecision.Clear
) {
  val stockQueries = mutable.ListBuffer.empty[StockQuery]
  val quotaRequests = mutable.ListBuffer.empty[QuotaRequest]
  val priceRequests = mutable.ListBuffer.empty[PriceRequest]
  val fraudScreenings = mutable.ListBuffer.empty[FraudScreening]

  // Every answer is there at once and each step runs where the one before it ended, so the allocation is complete
  // when `handle` returns.
  def allocate(order: Order): OrderAllocation = {
    val handler = new AllocateOrderHandler(
      inventory = query => {
        stockQueries += query
        Future.successful(StockLevel(Shop.warehouse, stock.getOrElse(query.sku, 0)))
      },
      quota = request => {
        quotaRequests += request
        Future.successful(quota(request))
      },
      pricing = request => {
        priceRequests += request
        Future.successful(PriceQuote(request.skus.map(sku => SkuPrice(sku, prices.getOrElse(sku, Shop.listPrice)))))
      },
      fraud = request => {
        fraudScreenings += request
        Future.successful(FraudVerdict(fraud))
      }
    )(ExecutionContext.parasitic)
    handler.handle(order).value.get.get
  }
}

object Shop {
  val warehouse = "BKK-1"
  val listPrice = BigDecimal("10.00")

  def order(lines: OrderLine*): Order = orderOf(MemberTier.Standard, lines: _*)

  def orderOf(tier: MemberTier, lines: OrderLine*): Order =
    Order("order-1", Member("member-1", tier), "TH-CENTRAL", lines.toList)

  def line(sku: String, quantity: Int): OrderLine = OrderLine(sku, quantity)

  def reducedTo(units: Int): QuotaRequest => QuotaReservation = _ => QuotaReservation(QuotaDecision.Reduced, units)

  val denied: QuotaRequest => QuotaReservation = _ => QuotaReservation(QuotaDecision.Denied, 0)
}
