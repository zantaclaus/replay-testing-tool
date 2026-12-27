package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

import scala.concurrent.Future

trait FraudClient {
  def screen(request: FraudScreening): Future[FraudVerdict]
}

final case class FraudScreening(traceId: String, orderId: String, memberId: String, total: BigDecimal)

object FraudScreening {
  implicit val codec: Codec.AsObject[FraudScreening] = deriveCodec
}

final case class FraudVerdict(decision: FraudDecision)

object FraudVerdict {
  implicit val codec: Codec.AsObject[FraudVerdict] = deriveCodec
}

sealed trait FraudDecision

object FraudDecision {
  case object Clear extends FraudDecision
  case object Hold extends FraudDecision

  implicit val codec: Codec[FraudDecision] = EnumNames.codec(Clear, Hold)
}
