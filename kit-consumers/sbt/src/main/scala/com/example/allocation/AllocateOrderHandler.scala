package com.example.allocation

import scala.concurrent.{ExecutionContext, Future}

final class AllocateOrderHandler(inventory: InventoryClient)(implicit executionContext: ExecutionContext) {

  def handle(order: Order): Future[OrderAllocation] =
    inventory.lookup(StockQuery(order.sku)).map { stock =>
      val quantity = order.quantity.min(stock.available)
      val state = if (quantity == order.quantity) "ALLOCATED" else "BACKORDERED"
      OrderAllocation(order.orderId, state, stock.warehouse, quantity, backordered = order.quantity - quantity)
    }
}
