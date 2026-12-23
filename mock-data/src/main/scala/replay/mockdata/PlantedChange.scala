package replay.mockdata

import com.example.allocation.{LineState, LineStatus, Order, OrderAllocation, StockLevel}

import scala.math.BigDecimal.RoundingMode

/** A deliberate difference of v2 from v1. Whether a run shows it is decided here from what v1 recorded, by the trigger
  * the sample handler documents, never by running v2.
  */
private[mockdata] enum PlantedChange(val word: String):
  /** The line field `warehouse` is called `warehouseId`. */
  case Rename extends PlantedChange("rename")

  /** A line total is rounded half-even where v1 rounds half-up. */
  case Rounding extends PlantedChange("rounding")

  /** An order over a threshold is screened for fraud, a call no recording holds. */
  case Fraud extends PlantedChange("fraud")

  /** The bug: a line whose stock equals the quantity asked is back-ordered. */
  case Bug extends PlantedChange("bug")

private[mockdata] object PlantedChange:

  /** v2 screens an order whose total, as v2 rounds it, is over this. */
  private val ScreenedAbove = BigDecimal("5000.00")

  /** The changes a replay of this run through v2 runs into.
    *
    * @param stock
    *   the recorded answer of `inventory.lookup` for each sku of the order
    * @param allocation
    *   what v1 wrote
    */
  def triggered(order: Order, stock: Map[String, StockLevel], allocation: OrderAllocation): Set[PlantedChange] =
    val lines = allocation.lines
    val askedAllThereIs = order.lines
      .zip(lines)
      .exists: (asked, line) =>
        line.status == LineStatus.Allocated && stock(asked.sku).available == asked.quantity
    Set(
      Rename -> lines.exists(_.quantity > 0),
      Rounding -> lines.exists(line => total(line, RoundingMode.HALF_UP) != total(line, RoundingMode.HALF_EVEN)),
      Fraud -> (lines.map(total(_, RoundingMode.HALF_EVEN)).sum > ScreenedAbove),
      Bug -> askedAllThereIs
    ).collect { case (change, true) => change }

  private def total(line: LineState, rounding: RoundingMode.Value): BigDecimal =
    (line.unitPrice * line.quantity * (1 - line.discount)).setScale(2, rounding)
