package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.{deriveDecoder, deriveEncoder}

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

object LineState {
  // A line that got nothing has no warehouse id, and says so by leaving the field out.
  implicit val codec: Codec.AsObject[LineState] = Codec.AsObject.from(
    deriveDecoder[LineState],
    deriveEncoder[LineState].mapJsonObject(_.filter { case (_, value) => !value.isNull })
  )
}
