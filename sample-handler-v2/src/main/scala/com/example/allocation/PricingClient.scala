package com.example.allocation

import io.circe.Codec

trait PricingClient:
  def quote(request: PriceRequest): PriceQuote

final case class PriceRequest(traceId: String, region: String, skus: List[String]) derives Codec.AsObject

final case class PriceQuote(prices: List[SkuPrice]) derives Codec.AsObject:
  private val bySku = prices.map(price => price.sku -> price.unitPrice).toMap

  def unitPrice(sku: String): BigDecimal = bySku(sku)

final case class SkuPrice(sku: String, unitPrice: BigDecimal) derives Codec.AsObject
