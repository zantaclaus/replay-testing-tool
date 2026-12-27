package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

final case class Order(orderId: String, sku: String, quantity: Int)

object Order {
  implicit val codec: Codec.AsObject[Order] = deriveCodec
}
