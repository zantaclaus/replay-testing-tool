package replay.mockdata

import io.circe.Json
import io.circe.syntax.*
import replay.domain.Hour
import replay.recording.RecordedRun

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import java.util.SplittableRandom

/** The runs production recorded in one hour, drawn one after the other from the hour's own random numbers. */
private[mockdata] final class HourRuns private (random: SplittableRandom, hour: Hour, mix: Mix):
  import HourRuns.*

  private def next(recordedAt: Instant): GeneratedRun =
    val runId = random.uuid()
    val person = Person.drawn(random)
    val note = Canary.mark(random.pick(notes))
    val (recording, planted) = recorded(mix.kind(hour, random.nextDouble()), person.memberId)
    val run = RecordedRun(
      runId,
      recording.taskType,
      recording.state,
      recordedAt,
      recording.input.map(_.getBytes(UTF_8)),
      recording.calls.map(_.getBytes(UTF_8)),
      recording.output.map(_.getBytes(UTF_8))
    )
    GeneratedRun(ExportRow(run, person, note), planted)

  private def recorded(kind: RunKind, memberId: String): (Recording, Planted) = kind match
    case RunKind.Clean =>
      val run = AllocationRun.drawn(random, memberId)
      run.recording -> Planted.Allocation(run.changes)
    case RunKind.ReleaseOrder => ReleaseRun.drawn(random) -> Planted.Release
    case RunKind.ForeignTaskType => refund(memberId) -> Planted.ForeignTaskType
    case RunKind.UnknownState =>
      AllocationRun.drawn(random, memberId).recording.copy(state = StateNoAdapterKnows) -> Planted.UnknownState
    case RunKind.MalformedInput =>
      val whole = AllocationRun.drawn(random, memberId).recording
      whole.copy(input = whole.input.map(text => text.take(text.length / 2))) -> Planted.MalformedInput
    case RunKind.NullColumn =>
      val column = random.pick(PayloadColumn.values.toIndexedSeq)
      AllocationRun.drawn(random, memberId).recording.without(column) -> Planted.NullColumn(column)
    case RunKind.DroppedCall =>
      val run = AllocationRun.drawn(random, memberId)
      val dropped = random.nextInt(run.calls.size)
      run.copy(calls = run.calls.patch(dropped, Nil, 1)).recording -> Planted.DroppedCall(run.calls(dropped).call)

  private def refund(memberId: String): Recording =
    val orderId = s"ORD-${random.nextInt(100_000_000, 1_000_000_000)}".asJson
    val input = Json.obj("orderId" -> orderId, "memberId" -> memberId.asJson, "amount" -> random.nextInt(1, 500).asJson)
    val output = Json.obj("orderId" -> orderId, "state" -> TaskTypeNoHandlerOwns.state.asJson)
    Recording(
      TaskTypeNoHandlerOwns.name,
      TaskTypeNoHandlerOwns.state,
      Some(input.noSpaces),
      Some("[]"),
      Some(output.noSpaces)
    )

private[mockdata] object HourRuns:

  private object TaskTypeNoHandlerOwns:
    val name = "refund-order"
    val state = "REFUNDED"

  private val StateNoAdapterKnows = "CANCELLED"

  private val notes = Vector(
    "customer asked for a call before delivery",
    "second order this week, same address",
    "asked about the loyalty tier on the phone",
    "prefers contact by email"
  )

  private val MillisPerHour = 3_600_000L

  /** The runs of `hour` in the order they were recorded, a function of the seed, the hour, the peak and the mix. Each
    * run is made when the iterator reaches it.
    */
  def of(seed: Long, hour: Hour, peak: Int, mix: Mix): Iterator[GeneratedRun] =
    // The first generator spreads the seed over all 64 bits, so neighbouring seeds and neighbouring hours share nothing.
    val random = new SplittableRandom(new SplittableRandom(seed).nextLong() ^ hour.start.getEpochSecond)
    val count = Volume.runs(hour.hourOfDay, peak, busyness = random.nextDouble())
    val runs = new HourRuns(random, hour, mix)
    Iterator.tabulate(count)(index => runs.next(hour.start.plusMillis(index * MillisPerHour / count)))
