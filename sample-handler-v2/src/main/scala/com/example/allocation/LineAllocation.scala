package com.example.allocation

import scala.math.BigDecimal.RoundingMode

/** What a line gets before it has a price: first from stock, then within the member's quota. */
private[allocation] final case class LineAllocation(
    line: OrderLine,
    status: LineStatus,
    warehouse: Option[String],
    quantity: Int
) {

  def rejected: LineAllocation = copy(status = LineStatus.Rejected, warehouse = None, quantity = 0)

  def priced(unitPrice: BigDecimal, tier: MemberTier): LineState = {
    val discount = Discount.rate(tier, quantity)
    val total = (unitPrice * quantity * (1 - discount)).setScale(2, RoundingMode.HALF_EVEN)
    LineState(line.sku, status, warehouse, quantity, backordered, unitPrice, discount, total)
  }

  private def backordered: Int = if (status == LineStatus.Backordered) line.quantity - quantity else 0
}

private[allocation] object LineAllocation {

  def fromStock(line: OrderLine, stock: StockLevel): LineAllocation =
    if (stock.available > line.quantity)
      LineAllocation(line, LineStatus.Allocated, Some(stock.warehouse), line.quantity)
    else if (stock.available > 0)
      LineAllocation(line, LineStatus.Backordered, Some(stock.warehouse), stock.available)
    else LineAllocation(line, LineStatus.Backordered, None, 0)

  def withinQuota(allocations: List[LineAllocation], reservation: QuotaReservation): List[LineAllocation] =
    reservation.decision match {
      case QuotaDecision.Granted => allocations
      case QuotaDecision.Denied => allocations.map(_.rejected)
      case QuotaDecision.Reduced => wholeLinesWithin(allocations, reservation.units)
    }

  /** A reduced quota is spent in line order, and a line is never split: one that no longer fits is rejected. */
  private def wholeLinesWithin(allocations: List[LineAllocation], units: Int): List[LineAllocation] =
    allocations
      .foldLeft((List.empty[LineAllocation], units)) {
        case ((kept, left), allocation) if allocation.quantity <= left =>
          (allocation :: kept, left - allocation.quantity)
        case ((kept, left), allocation) => (allocation.rejected :: kept, left)
      }
      ._1
      .reverse
}
