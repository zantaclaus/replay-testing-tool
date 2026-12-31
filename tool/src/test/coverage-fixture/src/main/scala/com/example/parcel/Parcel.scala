package com.example.parcel

import io.circe.Codec
import io.circe.generic.semiauto.{deriveDecoder, deriveEncoder}

final case class Parcel(
    sku: String,
    units: Int,
    note: Option[String]
)

object Parcel {
  def apply(sku: String): Parcel =
    Parcel(sku, units = 1, note = None)

  implicit val codec: Codec.AsObject[Parcel] = Codec.AsObject.from(
    deriveDecoder[Parcel],
    deriveEncoder[Parcel].mapJsonObject(_.filter { case (_, value) => !value.isNull })
  )
}
