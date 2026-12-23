package com.example.allocation

import io.circe.parser.decode
import io.circe.syntax.*
import io.circe.{Decoder, Encoder}
import replay.adapter.{RecordedCalls, ReplayAdapter, Rule}

final class AllocateOrderReplay extends ReplayAdapter[Order]:

  def handler: String = "allocate-order"

  def states: java.util.Set[String] = java.util.Set.of("ALLOCATED", "PARTIALLY_ALLOCATED", "BACKORDERED", "REJECTED")

  def input(recordedInput: String): Order = decode[Order](recordedInput).toTry.get

  def replay(order: Order, calls: RecordedCalls): String =
    def recorded[A: Encoder, B: Decoder](service: String, operation: String)(request: A): B =
      decode[B](calls.answer(service, operation, request.asJson.noSpaces)).toTry.get

    AllocateOrderHandler(
      inventory = recorded("inventory", "lookup")(_),
      quota = recorded("quota", "reserve")(_),
      pricing = recorded("pricing", "quote")(_),
      fraud = recorded("fraud", "screen")(_)
    ).handle(order).asJson.noSpaces

  override def rules: java.util.List[Rule] = AllocateOrderRules.all
