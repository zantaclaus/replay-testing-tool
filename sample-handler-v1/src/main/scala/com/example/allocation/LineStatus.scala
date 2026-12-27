package com.example.allocation

import io.circe.Codec

sealed trait LineStatus

object LineStatus {
  case object Allocated extends LineStatus
  case object Backordered extends LineStatus
  case object Rejected extends LineStatus

  implicit val codec: Codec[LineStatus] = EnumNames.codec(Allocated, Backordered, Rejected)
}
