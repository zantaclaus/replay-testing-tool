package com.example.allocation

import io.circe.{Codec, Decoder, Encoder}

final case class LineState(
    sku: String,
    status: LineStatus,
    warehouseId: Option[String],
    quantity: Int,
    backordered: Int,
    unitPrice: BigDecimal,
    discount: BigDecimal,
    total: BigDecimal
)

object LineState:
  // A line that got nothing has no warehouse id, and says so by leaving the field out.
  given Codec.AsObject[LineState] = Codec.AsObject.from(
    Decoder.derived[LineState],
    Encoder.AsObject.derived[LineState].mapJsonObject(_.filter((_, value) => !value.isNull))
  )
