package com.example.allocation

import io.circe.Codec
import io.circe.derivation.ConfiguredEnumCodec

trait FraudClient:
  def screen(request: FraudScreening): FraudVerdict

final case class FraudScreening(traceId: String, orderId: String, memberId: String, total: BigDecimal)
    derives Codec.AsObject

final case class FraudVerdict(decision: FraudDecision) derives Codec.AsObject

enum FraudDecision derives ConfiguredEnumCodec:
  case Clear, Hold
