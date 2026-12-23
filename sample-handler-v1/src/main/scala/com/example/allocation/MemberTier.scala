package com.example.allocation

import io.circe.derivation.ConfiguredEnumCodec

enum MemberTier(val discount: BigDecimal) derives ConfiguredEnumCodec:
  case Standard extends MemberTier(BigDecimal(0))
  case Silver extends MemberTier(BigDecimal("0.02"))
  case Gold extends MemberTier(BigDecimal("0.05"))
