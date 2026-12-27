package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

import scala.concurrent.Future

trait InventoryClient {

  /** None for a SKU the inventory does not know. */
  def lookup(query: StockQuery): Future[Option[StockLevel]]

  /** The units of a SKU that are on their way from its supplier. */
  def incoming(sku: String): Future[Int]
}

final case class StockQuery(sku: String)

object StockQuery {
  implicit val codec: Codec.AsObject[StockQuery] = deriveCodec
}

final case class StockLevel(warehouse: String, available: Int)

object StockLevel {
  implicit val codec: Codec.AsObject[StockLevel] = deriveCodec
}
