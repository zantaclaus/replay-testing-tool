package replay.mockdata

import com.example.allocation.*
import io.circe.Json
import io.circe.syntax.*

import java.util.SplittableRandom

/** One run of v1's `allocate-order` handler, as recorded, and the changes of v2 it triggers. */
private[mockdata] final case class AllocationRun(
    input: Json,
    calls: Vector[RecordedCall],
    allocation: OrderAllocation,
    changes: Set[PlantedChange]
):
  def recording: Recording =
    Recording.of(AllocationRun.TaskType, allocation.state, input, calls, allocation.asJson)

private[mockdata] object AllocationRun:

  val TaskType = "allocate-order"

  private val tiers = Vector.fill(5)(MemberTier.Standard) ++ Vector.fill(3)(MemberTier.Silver) ++
    Vector.fill(2)(MemberTier.Gold)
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
    val order = Order(
      orderId = s"ORD-${random.nextInt(100_000_000, 1_000_000_000)}",
      member = Member(memberId, random.pick(tiers)),
      shippingRegion = random.pick(Catalogue.regions),
      lines = lines(random)
    )
    val shop = Shop.serving(order, random)
    val recorder = new CallRecorder(() => random.uuid())
    val handler = AllocateOrderHandler(
      recorder.inventory(shop.inventory),
      recorder.quota(shop.quota),
      recorder.pricing(shop.pricing)
    )
    val allocation = handler.handle(order)
    AllocationRun(
      input(order, random),
      recorder.calls,
      allocation,
      PlantedChange.triggered(order, shop.stock, allocation)
    )

  private def lines(random: SplittableRandom): List[OrderLine] =
    val skus = Iterator.continually(random.pick(Catalogue.skus)).distinct.take(random.pick(lineCounts)).toList
    skus.map(OrderLine(_, quantity(random)))

  /** Under 10 units, 10 to 24 and 25 or more each have their own volume discount. */
  private def quantity(random: SplittableRandom): Int =
    val draw = random.nextDouble()
    if draw < FewUnits then random.nextInt(1, 10)
    else if draw < FewUnits + ManyUnits then random.nextInt(10, 25)
    else random.nextInt(25, 41)

  // Free text inside an input: the adapter ignores the field, and a leak test has a canary to look for.
  private def input(order: Order, random: SplittableRandom): Json =
    if random.chance(WithDeliveryNote) then
      order.asJsonObject.add("deliveryNote", Canary.mark(random.pick(deliveryNotes)).asJson).asJson
    else order.asJson
