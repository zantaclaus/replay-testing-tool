package com.example.release

import io.circe.parser.decode
import io.circe.syntax.*
import replay.adapter.{RecordedCalls, ReplayAdapter, Rule}

final class ReleaseOrderReplay extends ReplayAdapter[ReleaseOrder]:

  def handler: String = "release-order"

  def states: java.util.Set[String] = java.util.Set.of("RELEASED", "PARTIALLY_RELEASED")

  def input(recordedInput: String): ReleaseOrder = decode[ReleaseOrder](recordedInput).toTry.get

  def replay(order: ReleaseOrder, calls: RecordedCalls): String =
    ReleaseOrderHandler(request =>
      decode[ReleaseReceipt](calls.answer("inventory", "release", request.asJson.noSpaces)).toTry.get
    ).handle(order).asJson.noSpaces

  override def rules: java.util.List[Rule] = java.util.List.of(
    Rule.ignore("call:inventory.release:request/traceId").approved("a trace id is generated per call")
  )
