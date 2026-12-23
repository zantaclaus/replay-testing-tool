package com.example.allocation

import io.circe.Codec

final case class Order(orderId: String, member: Member, shippingRegion: String, lines: List[OrderLine])
    derives Codec.AsObject

final case class Member(id: String, tier: MemberTier) derives Codec.AsObject

final case class OrderLine(sku: String, quantity: Int) derives Codec.AsObject
