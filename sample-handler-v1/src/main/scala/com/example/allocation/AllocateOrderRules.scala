package com.example.allocation

import replay.adapter.Rule

object AllocateOrderRules:

  val all: java.util.List[Rule] = java.util.List.of(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per call")
  )
