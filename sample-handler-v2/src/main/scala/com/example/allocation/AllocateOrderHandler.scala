package com.example.allocation

import com.example.tracing.TraceId

import scala.concurrent.{ExecutionContext, Future}

final class AllocateOrderHandler(
    inventory: InventoryClient,
    quota: QuotaClient,
    pricing: PricingClient,
    fraud: FraudClient
)(implicit executionContext: ExecutionContext) {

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
      isHeld <- held(order, lines.map(_.total).sum)
    } yield OrderAllocation(order.orderId, if (isHeld) OrderState.Held else summary.state, lines, summary)

  private def held(order: Order, total: BigDecimal): Future[Boolean] =
    if (total > AllocateOrderHandler.screenedAbove)
      fraud
        .screen(FraudScreening(TraceId.next(), order.orderId, order.member.id, total))
        .map(_.decision == FraudDecision.Hold)
    else Future.successful(false)
}

object AllocateOrderHandler {
  val screenedAbove: BigDecimal = BigDecimal("5000.00")
}
