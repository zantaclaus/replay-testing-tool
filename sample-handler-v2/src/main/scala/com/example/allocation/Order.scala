package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

final case class Order(orderId: String, member: Member, shippingRegion: String, lines: List[OrderLine])

object Order {
  implicit val codec: Codec.AsObject[Order] = deriveCodec
}

final case class Member(id: String, tier: MemberTier)

object Member {
  implicit val codec: Codec.AsObject[Member] = deriveCodec
}

final case class OrderLine(sku: String, quantity: Int)

object OrderLine {
  implicit val codec: Codec.AsObject[OrderLine] = deriveCodec
}
