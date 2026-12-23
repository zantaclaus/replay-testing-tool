package replay.mockdata

import com.example.release.*
import io.circe.syntax.*

import java.util.SplittableRandom

private[mockdata] object ReleaseRun:

  val TaskType = "release-order"

  private val TakenBackWhole = 0.92

  /** Draws an order with held stock and has v1's `release-order` handler release it with every call recorded. */
  def drawn(random: SplittableRandom): Recording =
    val region = random.pick(Catalogue.regions)
    val skus = Iterator.continually(random.pick(Catalogue.skus)).distinct.take(random.nextInt(1, 4)).toList
    val order = ReleaseOrder(
      orderId = s"ORD-${random.nextInt(100_000_000, 1_000_000_000)}",
      lines = skus.map(HeldLine(_, random.pick(Catalogue.warehouses(region)), random.nextInt(1, 25)))
    )
    val warehouse: StockReleaseClient = request =>
      ReleaseReceipt(if random.chance(TakenBackWhole) then request.quantity else random.nextInt(request.quantity))
    val recorder = new CallRecorder(() => random.uuid())
    val release = ReleaseOrderHandler(recorder.stockRelease(warehouse)).handle(order)
    Recording.of(TaskType, release.state, order.asJson, recorder.calls, release.asJson)
