package com.example.allocation

import com.example.tracing.TraceId

import scala.concurrent.{ExecutionContext, Future}

final class AllocateOrderHandler(inventory: InventoryClient, quota: QuotaClient, pricing: PricingClient)(implicit
    executionContext: ExecutionContext
) {

  def handle(order: Order): Future[OrderAllocation] =
    for {
      inStock <- Future.traverse(order.lines) { line =>
        inventory
          .lookup(StockQuery(TraceId.next(), line.sku, order.shippingRegion))
          .map(LineAllocation.fromStock(line, _))
      }
      reservation <- quota.reserve(QuotaRequest(TraceId.next(), order.member.id, inStock.map(_.quantity).sum))
      quote <- pricing.quote(PriceRequest(TraceId.next(), order.shippingRegion, order.lines.map(_.sku)))
      lines = LineAllocation
        .withinQuota(inStock, reservation)
        .map(allocation => allocation.priced(quote.unitPrice(allocation.line.sku), order.member.tier))
      summary = AllocationSummary.of(order, lines)
    } yield OrderAllocation(order.orderId, summary.state, lines, summary)
}
