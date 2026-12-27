package com.example.release

import com.example.tracing.TraceId

final class ReleaseOrderHandler(stock: StockReleaseClient) {

  def handle(order: ReleaseOrder): OrderRelease = {
    val lines = order.lines.map { line =>
      val receipt = stock.release(StockRelease(TraceId.next(), line.sku, line.warehouse, line.quantity))
      ReleasedLine(line.sku, receipt.released, stillHeld = line.quantity - receipt.released)
    }
    val state = if (lines.forall(_.stillHeld == 0)) ReleaseState.Released else ReleaseState.PartiallyReleased
    OrderRelease(order.orderId, state, lines)
  }
}
