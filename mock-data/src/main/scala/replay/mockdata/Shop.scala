package replay.mockdata

import io.circe.Json
import io.circe.syntax.*
import replay.domain.CallName

import java.util.SplittableRandom

/** The services behind `allocate-order` as they answer one order: what each line's warehouse has in stock, what the
  * member's quota allows, and the list prices.
  *
  * @param reserve
  *   what `quota.reserve` answers when asked for a number of units
  */
private[mockdata] final class Shop(val stock: Map[String, Stock], reserve: Int => Json):

  /** What the service of a call answers a request, in the fields and the order production's services write. */
  def answer(call: CallName, request: Json): Json = call match
    case Calls.inventoryLookup =>
      val found = stock(request.hcursor.get[String]("sku").toTry.get)
      Json.obj("warehouse" -> found.warehouse.asJson, "available" -> found.available.asJson)
    case Calls.quotaReserve => reserve(request.hcursor.get[Int]("units").toTry.get)
    case Calls.pricingQuote =>
      val skus = request.hcursor.get[List[String]]("skus").toTry.get
      val prices = skus.map(sku => Json.obj("sku" -> sku.asJson, "unitPrice" -> Catalogue.unitPrice(sku).asJson))
      Json.obj("prices" -> prices.asJson)

private[mockdata] object Shop:

  private val PlentyInStock = 0.82
  private val ExactlyWhatIsAsked = 0.03
  private val SomeInStock = 0.10

  private val QuotaGranted = 0.90
  private val QuotaReduced = 0.07

  def serving(region: String, lines: List[AskedLine], random: SplittableRandom): Shop =
    val stock = lines.map: line =>
      val warehouse = random.pick(Catalogue.warehouses(region))
      line.sku -> Stock(warehouse, available(line.quantity, random))
    new Shop(stock.toMap, reservation(random))

  private def available(asked: Int, random: SplittableRandom): Int =
    val draw = random.nextDouble()
    if draw < PlentyInStock then asked + 1 + random.nextInt(200)
    else if draw < PlentyInStock + ExactlyWhatIsAsked then asked
    else if draw < PlentyInStock + ExactlyWhatIsAsked + SomeInStock then random.nextInt(asked)
    else 0

  private def reservation(random: SplittableRandom): Int => Json =
    val draw = random.nextDouble()
    if draw < QuotaGranted then units => reserved("GRANTED", units)
    else if draw < QuotaGranted + QuotaReduced then
      val quartersLeft = random.nextInt(1, 4)
      units => reserved("REDUCED", units * quartersLeft / 4)
    else _ => reserved("DENIED", 0)

  private def reserved(decision: String, units: Int): Json =
    Json.obj("decision" -> decision.asJson, "units" -> units.asJson)
