package com.example.allocation

import io.circe.Codec

trait InventoryClient:
  def lookup(query: StockQuery): StockLevel

final case class StockQuery(traceId: String, sku: String, region: String) derives Codec.AsObject

final case class StockLevel(warehouse: String, available: Int) derives Codec.AsObject
