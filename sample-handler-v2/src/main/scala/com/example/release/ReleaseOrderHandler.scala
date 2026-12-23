package com.example.release

import java.util.UUID

final class ReleaseOrderHandler(stock: StockReleaseClient):

  def handle(order: ReleaseOrder): OrderRelease =
    val lines = order.lines.map: line =>
      val receipt = stock.release(StockRelease(UUID.randomUUID().toString, line.sku, line.warehouse, line.quantity))
      ReleasedLine(line.sku, receipt.released, stillHeld = line.quantity - receipt.released)
    val state = if lines.forall(_.stillHeld == 0) then ReleaseState.Released else ReleaseState.PartiallyReleased
    OrderRelease(order.orderId, state, lines)
