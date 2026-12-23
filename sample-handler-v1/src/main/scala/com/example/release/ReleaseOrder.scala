package com.example.release

import io.circe.Codec

final case class ReleaseOrder(orderId: String, lines: List[HeldLine]) derives Codec.AsObject

final case class HeldLine(sku: String, warehouse: String, quantity: Int) derives Codec.AsObject
