package replay.mockdata

import com.example.allocation.{InventoryClient, PricingClient, QuotaClient}
import com.example.release.StockReleaseClient
import io.circe.syntax.*
import io.circe.{Encoder, Json}
import replay.domain.CallName

/** Stands between a handler and the services it calls, and keeps every call with its answer in the order they were
  * made, as production's recorder does. One per run.
  */
private[mockdata] final class CallRecorder(traceId: () => String):

  private val recorded = Vector.newBuilder[RecordedCall]

  def calls: Vector[RecordedCall] = recorded.result()

  def inventory(client: InventoryClient): InventoryClient = recording(Calls.inventoryLookup, client.lookup)(_)

  def quota(client: QuotaClient): QuotaClient = recording(Calls.quotaReserve, client.reserve)(_)

  def pricing(client: PricingClient): PricingClient = recording(Calls.pricingQuote, client.quote)(_)

  def stockRelease(client: StockReleaseClient): StockReleaseClient =
    recording(Calls.inventoryRelease, client.release)(_)

  private def recording[A: Encoder, B: Encoder](call: CallName, answer: A => B)(request: A): B =
    val response = answer(request)
    recorded += RecordedCall(call, withSeededTraceId(request.asJson), response.asJson)
    response

  // The handler draws a random trace id for each request. The recording has to be a function of the seed, so the
  // recorded request carries a seeded one in its place.
  private def withSeededTraceId(request: Json): Json = request.mapObject(_.add("traceId", traceId().asJson))
