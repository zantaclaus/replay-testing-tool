package com.example.allocation

import replay.adapter.Rule

object AllocateOrderRules:

  val all: java.util.List[Rule] = java.util.List.of(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per call"),
    Rule.expected("state:/lines/*/warehouse").approved("v2 renames warehouse to warehouseId"),
    Rule.expected("state:/lines/*/warehouseId").approved("v2 renames warehouse to warehouseId"),
    Rule.expected("state:/lines/*/total").proposed("v2 rounds half-even, waiting for finance")
  )
