package com.example.allocation

import io.circe.Codec

final case class OrderAllocation(orderId: String, state: OrderState, lines: List[LineState], summary: AllocationSummary)
    derives Codec.AsObject
