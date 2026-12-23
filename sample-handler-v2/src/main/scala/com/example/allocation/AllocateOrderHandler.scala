package com.example.allocation

import java.util.UUID

final class AllocateOrderHandler(
    inventory: InventoryClient,
    quota: QuotaClient,
    pricing: PricingClient,
    fraud: FraudClient
):

  def handle(order: Order): OrderAllocation =
    val inStock = order.lines.map: line =>
      LineAllocation.fromStock(line, inventory.lookup(StockQuery(traceId(), line.sku, order.shippingRegion)))
    val reservation = quota.reserve(QuotaRequest(traceId(), order.member.id, inStock.map(_.quantity).sum))
    val quote = pricing.quote(PriceRequest(traceId(), order.shippingRegion, order.lines.map(_.sku)))

    val lines = LineAllocation
      .withinQuota(inStock, reservation)
      .map(allocation => allocation.priced(quote.unitPrice(allocation.line.sku), order.member.tier))
    val summary = AllocationSummary.of(order, lines)
    val state = if held(order, lines.map(_.total).sum) then OrderState.Held else summary.state
    OrderAllocation(order.orderId, state, lines, summary)

  private def held(order: Order, total: BigDecimal): Boolean =
    total > AllocateOrderHandler.screenedAbove &&
      fraud.screen(FraudScreening(traceId(), order.orderId, order.member.id, total)).decision == FraudDecision.Hold

  private def traceId(): String = UUID.randomUUID().toString

object AllocateOrderHandler:
  val screenedAbove: BigDecimal = BigDecimal("5000.00")
