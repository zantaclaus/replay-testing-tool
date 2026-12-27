package com.example.allocation

import com.example.json.Circe
import replay.kit.{Description, HandlerReplay, JsonCodec, Recorded}

import scala.concurrent.Future

final class AllocateOrderReplay
    extends HandlerReplay[Order, OrderAllocation](AllocateOrderReplay.description, AllocateOrderReplay.codec) {

  private val inventory = fake[InventoryClient]("inventory")
  private val quota = fake[QuotaClient]("quota")
  private val pricing = fake[PricingClient]("pricing")
  private val fraud = fake[FraudClient]("fraud")

  protected def handle(order: Order, recorded: Recorded): Future[OrderAllocation] = {
    import recorded.executionContext
    new AllocateOrderHandler(recorded(inventory), recorded(quota), recorded(pricing), recorded(fraud)).handle(order)
  }
}

object AllocateOrderReplay {

  private val description = Description(
    handler = "allocate-order",
    states = Set("ALLOCATED", "PARTIALLY_ALLOCATED", "BACKORDERED", "REJECTED"),
    rules = AllocateOrderRules.all
  )

  private val codec = JsonCodec.of(
    Circe.entry[Order],
    Circe.entry[OrderAllocation],
    Circe.entry[StockQuery],
    Circe.entry[StockLevel],
    Circe.entry[QuotaRequest],
    Circe.entry[QuotaReservation],
    Circe.entry[PriceRequest],
    Circe.entry[PriceQuote],
    Circe.entry[FraudScreening],
    Circe.entry[FraudVerdict]
  )
}
