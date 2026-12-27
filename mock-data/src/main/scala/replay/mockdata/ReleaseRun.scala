package replay.mockdata

import io.circe.Json
import io.circe.parser.parse
import io.circe.syntax.*

import java.util.SplittableRandom

private[mockdata] object ReleaseRun:

  val TaskType = "release-order"

  private val TakenBackWhole = 0.92

  /** Draws an order with held stock and has v1's `release-order` handler release it with every call recorded. */
  def drawn(random: SplittableRandom): Recording =
    val region = random.pick(Catalogue.regions)
    val skus = Iterator.continually(random.pick(Catalogue.skus)).distinct.take(random.nextInt(1, 4)).toList
    val orderId = s"ORD-${random.nextInt(100_000_000, 1_000_000_000)}"
    val lines = skus.map: sku =>
      Json.obj(
        "sku" -> sku.asJson,
        "warehouse" -> random.pick(Catalogue.warehouses(region)).asJson,
        "quantity" -> random.nextInt(1, 25).asJson
      )
    val order = Json.obj("orderId" -> orderId.asJson, "lines" -> lines.asJson)
    // The warehouse behind `inventory.release`: it takes back all of a line, or less.
    val recorder = new CallRecorder(
      (_, request) =>
        val quantity = request.hcursor.get[Int]("quantity").toTry.get
        Json.obj("released" -> (if random.chance(TakenBackWhole) then quantity else random.nextInt(quantity)).asJson)
      ,
      () => random.uuid()
    )
    val output = parse(SampleBuild.v1.replay(SampleHandler.ReleaseOrder, order.noSpaces, recorder)).toTry.get
    Recording.of(TaskType, order, recorder.calls, output)
