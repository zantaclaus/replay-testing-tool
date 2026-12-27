package replay.mockdata

import io.circe.Json
import io.circe.parser.parse
import io.circe.syntax.*

import java.util.SplittableRandom

/** One run of v1's `allocate-order` handler, as recorded, and the changes of v2 it triggers. */
private[mockdata] final case class AllocationRun(
    input: Json,
    calls: Vector[RecordedCall],
    output: Json,
    changes: Set[PlantedChange]
):
  def recording: Recording = Recording.of(AllocationRun.TaskType, input, calls, output)

private[mockdata] object AllocationRun:

  val TaskType = "allocate-order"

  private val tiers = Vector.fill(5)("STANDARD") ++ Vector.fill(3)("SILVER") ++ Vector.fill(2)("GOLD")
  private val lineCounts = Vector(1, 1, 1, 1, 2, 2, 2, 3, 3, 4)
  private val deliveryNotes = Vector(
    "leave with the guard at gate 2",
    "call before delivery, the bell is broken",
    "a gift, please no invoice in the box"
  )

  private val FewUnits = 0.70
  private val ManyUnits = 0.20
  private val WithDeliveryNote = 0.10

  /** Draws an order and the shop that serves it, and has v1's handler allocate it with every call recorded. */
  def drawn(random: SplittableRandom, memberId: String): AllocationRun =
    val orderId = s"ORD-${random.nextInt(100_000_000, 1_000_000_000)}"
    val member = Json.obj("id" -> memberId.asJson, "tier" -> random.pick(tiers).asJson)
    val region = random.pick(Catalogue.regions)
    val asked = lines(random)
    val order = Json.obj(
      "orderId" -> orderId.asJson,
      "member" -> member,
      "shippingRegion" -> region.asJson,
      "lines" -> asked.map(line => Json.obj("sku" -> line.sku.asJson, "quantity" -> line.quantity.asJson)).asJson
    )
    val shop = Shop.serving(region, asked, random)
    val recorder = new CallRecorder(shop.answer, () => random.uuid())
    val output = parse(SampleBuild.v1.replay(SampleHandler.AllocateOrder, order.noSpaces, recorder)).toTry.get
    AllocationRun(input(order, random), recorder.calls, output, PlantedChange.triggered(asked, shop.stock, output))

  private def lines(random: SplittableRandom): List[AskedLine] =
    val skus = Iterator.continually(random.pick(Catalogue.skus)).distinct.take(random.pick(lineCounts)).toList
    skus.map(AskedLine(_, quantity(random)))

  /** Under 10 units, 10 to 24 and 25 or more each have their own volume discount. */
  private def quantity(random: SplittableRandom): Int =
    val draw = random.nextDouble()
    if draw < FewUnits then random.nextInt(1, 10)
    else if draw < FewUnits + ManyUnits then random.nextInt(10, 25)
    else random.nextInt(25, 41)

  // Free text inside an input: the adapter ignores the field, and a leak test has a canary to look for.
  private def input(order: Json, random: SplittableRandom): Json =
    if random.chance(WithDeliveryNote) then
      order.mapObject(_.add("deliveryNote", Canary.mark(random.pick(deliveryNotes)).asJson))
    else order
