package com.example.allocation

import io.circe.Codec

sealed trait OrderState

object OrderState {
  case object Allocated extends OrderState
  case object PartiallyAllocated extends OrderState
  case object Backordered extends OrderState
  case object Rejected extends OrderState
  case object Held extends OrderState

  implicit val codec: Codec[OrderState] = EnumNames.codec(Allocated, PartiallyAllocated, Backordered, Rejected, Held)
}
