package com.example.allocation

import scala.concurrent.{ExecutionContext, Future}

final class AllocateOrderHandler(inventory: InventoryClient)(implicit executionContext: ExecutionContext) {

  def handle(order: Order): Future[OrderAllocation] =
    for {
      stock <- inventory.lookup(StockQuery(order.sku))
      quantity = order.quantity.min(stock.fold(0)(_.available))
      missing = order.quantity - quantity
      incoming <- if (missing > 0) inventory.incoming(order.sku) else Future.successful(0)
    } yield {
      val state = if (missing == 0) "ALLOCATED" else if (missing <= incoming) "BACKORDERED" else "REJECTED"
      OrderAllocation(order.orderId, state, stock.map(_.warehouse), quantity, missing)
    }
}
