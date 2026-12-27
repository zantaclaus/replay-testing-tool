package com.example.allocation

import io.circe.Codec
import io.circe.generic.semiauto.deriveCodec

final case class AllocationSummary(unitsAsked: Int, unitsAllocated: Int, unitsBackordered: Int) {

  def state: OrderState =
    if (unitsAllocated == unitsAsked) OrderState.Allocated
    else if (unitsAllocated > 0) OrderState.PartiallyAllocated
    else if (unitsBackordered > 0) OrderState.Backordered
    else OrderState.Rejected
}

object AllocationSummary {
  implicit val codec: Codec.AsObject[AllocationSummary] = deriveCodec

  def of(order: Order, lines: List[LineState]): AllocationSummary = AllocationSummary(
    unitsAsked = order.lines.map(_.quantity).sum,
    unitsAllocated = lines.map(_.quantity).sum,
    unitsBackordered = lines.map(_.backordered).sum
  )
}
