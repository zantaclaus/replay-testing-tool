package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

import scala.concurrent.Future

trait PricingClient {
  def quote(request: PriceRequest): Future[PriceQuote]
}

final case class PriceRequest(traceId: String, region: String, skus: List[String])

object PriceRequest {
  implicit val codec: Codec.AsObject[PriceRequest] = deriveCodec
}

final case class PriceQuote(prices: List[SkuPrice]) {
  private val bySku = prices.map(price => price.sku -> price.unitPrice).toMap

  def unitPrice(sku: String): BigDecimal = bySku(sku)
}

object PriceQuote {
  implicit val codec: Codec.AsObject[PriceQuote] = deriveCodec
}

final case class SkuPrice(sku: String, unitPrice: BigDecimal)

object SkuPrice {
  implicit val codec: Codec.AsObject[SkuPrice] = deriveCodec
}
