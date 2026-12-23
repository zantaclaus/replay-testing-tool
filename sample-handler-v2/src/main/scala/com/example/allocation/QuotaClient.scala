package com.example.allocation

import io.circe.Codec
import io.circe.derivation.ConfiguredEnumCodec

trait QuotaClient:
  def reserve(request: QuotaRequest): QuotaReservation

final case class QuotaRequest(traceId: String, memberId: String, units: Int) derives Codec.AsObject

final case class QuotaReservation(decision: QuotaDecision, units: Int) derives Codec.AsObject

enum QuotaDecision derives ConfiguredEnumCodec:
  case Granted, Reduced, Denied
