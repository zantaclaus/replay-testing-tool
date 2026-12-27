package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

final case class OrderAllocation(orderId: String, state: String, warehouse: String, quantity: Int, backordered: Int)

object OrderAllocation {
  implicit val codec: Codec.AsObject[OrderAllocation] = deriveCodec
}
