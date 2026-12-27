package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

import scala.concurrent.Future

trait InventoryClient {
  def lookup(query: StockQuery): Future[StockLevel]
}

final case class StockQuery(traceId: String, sku: String, region: String)

object StockQuery {
  implicit val codec: Codec.AsObject[StockQuery] = deriveCodec
}

final case class StockLevel(warehouse: String, available: Int)

object StockLevel {
  implicit val codec: Codec.AsObject[StockLevel] = deriveCodec
}
