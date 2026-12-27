package com.example.allocation

import com.example.json.Circe
import replay.kit.{Description, HandlerReplay, JsonCodec, Recorded}

import scala.concurrent.Future

/** The replay adapter of `allocate-order`: the handler, run on a recorded input with its client answered from the
  * recording.
  */
final class AllocateOrderReplay
    extends HandlerReplay[Order, OrderAllocation](AllocateOrderReplay.description, AllocateOrderReplay.codec) {

  private val inventory = fake[ReplayedInventoryClient]("inventory")

  protected def handle(order: Order, recorded: Recorded): Future[OrderAllocation] = {
    import recorded.executionContext
    new AllocateOrderHandler(recorded(inventory)).handle(order)
  }
}

object AllocateOrderReplay {

  private val description =
    Description(handler = "allocate-order", states = Set("ALLOCATED", "BACKORDERED", "REJECTED"))

  private val codec = JsonCodec.of(
    Circe.entry[Order],
    Circe.entry[OrderAllocation],
    Circe.entry[StockQuery],
    Circe.entry[Option[StockLevel]]
  )
}
