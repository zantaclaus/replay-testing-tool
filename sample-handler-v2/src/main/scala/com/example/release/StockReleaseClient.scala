package com.example.release

import io.circe.Codec

trait StockReleaseClient:
  def release(request: StockRelease): ReleaseReceipt

final case class StockRelease(traceId: String, sku: String, warehouse: String, quantity: Int) derives Codec.AsObject

final case class ReleaseReceipt(released: Int) derives Codec.AsObject
