package com.example.allocation

import io.circe.Codec

final case class AllocationSummary(unitsAsked: Int, unitsAllocated: Int, unitsBackordered: Int) derives Codec.AsObject:

  def state: OrderState =
    if unitsAllocated == unitsAsked then OrderState.Allocated
    else if unitsAllocated > 0 then OrderState.PartiallyAllocated
    else if unitsBackordered > 0 then OrderState.Backordered
    else OrderState.Rejected

object AllocationSummary:
  def of(order: Order, lines: List[LineState]): AllocationSummary = AllocationSummary(
    unitsAsked = order.lines.map(_.quantity).sum,
    unitsAllocated = lines.map(_.quantity).sum,
    unitsBackordered = lines.map(_.backordered).sum
  )
