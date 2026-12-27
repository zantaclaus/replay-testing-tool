package com.example.release

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

trait StockReleaseClient {
  def release(request: StockRelease): ReleaseReceipt
}

final case class StockRelease(traceId: String, sku: String, warehouse: String, quantity: Int)

object StockRelease {
  implicit val codec: Codec.AsObject[StockRelease] = deriveCodec
}

final case class ReleaseReceipt(released: Int)

object ReleaseReceipt {
  implicit val codec: Codec.AsObject[ReleaseReceipt] = deriveCodec
}
