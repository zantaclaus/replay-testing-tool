package com.example.allocation

import io.circe.Codec

sealed abstract class MemberTier(val discount: BigDecimal)

object MemberTier {
  case object Standard extends MemberTier(BigDecimal(0))
  case object Silver extends MemberTier(BigDecimal("0.02"))
  case object Gold extends MemberTier(BigDecimal("0.05"))

  implicit val codec: Codec[MemberTier] = EnumNames.codec(Standard, Silver, Gold)
}
