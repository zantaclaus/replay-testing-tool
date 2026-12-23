package replay.mockdata

import com.example.allocation.*

import java.util.SplittableRandom

/** The services behind `allocate-order` as they answer one order: what each line's warehouse has in stock, what the
  * member's quota allows, and the list prices.
  */
private[mockdata] final class Shop(val stock: Map[String, StockLevel], reserve: Int => QuotaReservation):

  val inventory: InventoryClient = query => stock(query.sku)

  val quota: QuotaClient = request => reserve(request.units)

  val pricing: PricingClient = request => PriceQuote(request.skus.map(sku => SkuPrice(sku, Catalogue.unitPrice(sku))))

private[mockdata] object Shop:

  private val PlentyInStock = 0.82
  private val ExactlyWhatIsAsked = 0.03
  private val SomeInStock = 0.10

  private val QuotaGranted = 0.90
  private val QuotaReduced = 0.07

  def serving(order: Order, random: SplittableRandom): Shop =
    val stock = order.lines.map: line =>
      val warehouse = random.pick(Catalogue.warehouses(order.shippingRegion))
      line.sku -> StockLevel(warehouse, available(line.quantity, random))
    new Shop(stock.toMap, reservation(random))

  private def available(asked: Int, random: SplittableRandom): Int =
    val draw = random.nextDouble()
    if draw < PlentyInStock then asked + 1 + random.nextInt(200)
    else if draw < PlentyInStock + ExactlyWhatIsAsked then asked
    else if draw < PlentyInStock + ExactlyWhatIsAsked + SomeInStock then random.nextInt(asked)
    else 0

  private def reservation(random: SplittableRandom): Int => QuotaReservation =
    val draw = random.nextDouble()
    if draw < QuotaGranted then units => QuotaReservation(QuotaDecision.Granted, units)
    else if draw < QuotaGranted + QuotaReduced then
      val quartersLeft = random.nextInt(1, 4)
      units => QuotaReservation(QuotaDecision.Reduced, units * quartersLeft / 4)
    else _ => QuotaReservation(QuotaDecision.Denied, 0)
