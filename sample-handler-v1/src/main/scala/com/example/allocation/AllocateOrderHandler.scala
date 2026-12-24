package com.example.allocation

import com.example.tracing.TraceId

final class AllocateOrderHandler(inventory: InventoryClient, quota: QuotaClient, pricing: PricingClient):

  def handle(order: Order): OrderAllocation =
    val inStock = order.lines.map: line =>
      LineAllocation.fromStock(line, inventory.lookup(StockQuery(TraceId.next(), line.sku, order.shippingRegion)))
    val reservation = quota.reserve(QuotaRequest(TraceId.next(), order.member.id, inStock.map(_.quantity).sum))
    val quote = pricing.quote(PriceRequest(TraceId.next(), order.shippingRegion, order.lines.map(_.sku)))

    val lines = LineAllocation
      .withinQuota(inStock, reservation)
      .map(allocation => allocation.priced(quote.unitPrice(allocation.line.sku), order.member.tier))
    val summary = AllocationSummary.of(order, lines)
    OrderAllocation(order.orderId, summary.state, lines, summary)
