package com.example.release

import com.example.json.Circe
import replay.adapter.Rule
import replay.kit.{Description, HandlerReplay, JsonCodec, Recorded}

import scala.concurrent.Future

final class ReleaseOrderReplay
    extends HandlerReplay[ReleaseOrder, OrderRelease](ReleaseOrderReplay.description, ReleaseOrderReplay.codec) {

  private val stock = fake[StockReleaseClient]("inventory")

  protected def handle(order: ReleaseOrder, recorded: Recorded): Future[OrderRelease] =
    Future.successful(new ReleaseOrderHandler(recorded(stock)).handle(order))
}

object ReleaseOrderReplay {

  private val description = Description(
    handler = "release-order",
    states = Set("RELEASED", "PARTIALLY_RELEASED"),
    rules = List(Rule.ignore("call:inventory.release:request/traceId").approved("a trace id is generated per call"))
  )

  private val codec = JsonCodec.of(
    Circe.entry[ReleaseOrder],
    Circe.entry[OrderRelease],
    Circe.entry[StockRelease],
    Circe.entry[ReleaseReceipt]
  )
}
