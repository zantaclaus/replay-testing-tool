package com.example.release

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

final case class ReleaseOrder(orderId: String, lines: List[HeldLine])

object ReleaseOrder {
  implicit val codec: Codec.AsObject[ReleaseOrder] = deriveCodec
}

final case class HeldLine(sku: String, warehouse: String, quantity: Int)

object HeldLine {
  implicit val codec: Codec.AsObject[HeldLine] = deriveCodec
}
