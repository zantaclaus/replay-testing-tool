package com.example.release

import io.circe.generic.semiauto.deriveCodec
import io.circe.{Codec, Decoder, Encoder}

final case class OrderRelease(orderId: String, state: ReleaseState, lines: List[ReleasedLine])

object OrderRelease {
  implicit val codec: Codec.AsObject[OrderRelease] = deriveCodec
}

final case class ReleasedLine(sku: String, released: Int, stillHeld: Int)

object ReleasedLine {
  implicit val codec: Codec.AsObject[ReleasedLine] = deriveCodec
}

sealed abstract class ReleaseState(val name: String)

object ReleaseState {
  case object Released extends ReleaseState("RELEASED")
  case object PartiallyReleased extends ReleaseState("PARTIALLY_RELEASED")

  implicit val codec: Codec[ReleaseState] = Codec.from(
    Decoder.decodeString.emap(name => List(Released, PartiallyReleased).find(_.name == name).toRight("not a state")),
    Encoder.encodeString.contramap(_.name)
  )
}
