package com.example.allocation

import replay.adapter.Rule

object AllocateOrderRules {

  val all: List[Rule] = List(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per call")
  )
}
