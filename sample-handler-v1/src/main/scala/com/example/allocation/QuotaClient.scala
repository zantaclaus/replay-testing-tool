package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

import scala.concurrent.Future

trait QuotaClient {
  def reserve(request: QuotaRequest): Future[QuotaReservation]
}

final case class QuotaRequest(traceId: String, memberId: String, units: Int)

object QuotaRequest {
  implicit val codec: Codec.AsObject[QuotaRequest] = deriveCodec
}

final case class QuotaReservation(decision: QuotaDecision, units: Int)

object QuotaReservation {
  implicit val codec: Codec.AsObject[QuotaReservation] = deriveCodec
}

sealed trait QuotaDecision

object QuotaDecision {
  case object Granted extends QuotaDecision
  case object Reduced extends QuotaDecision
  case object Denied extends QuotaDecision

  implicit val codec: Codec[QuotaDecision] = EnumNames.codec(Granted, Reduced, Denied)
}
