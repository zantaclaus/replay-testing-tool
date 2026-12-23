package replay.mockdata

import io.circe.parser.parse
import io.circe.{Decoder, Json}
import replay.adapter.{RecordedCalls, ReplayAdapter}
import replay.domain.Hour
import replay.recording.RecordedRun

import java.nio.charset.StandardCharsets.UTF_8

object Fixtures:

  val seed = 42L

  /** Small enough that an afternoon hour is a few hundred runs. */
  val peak = 400

  /** Every planted kind often enough that a small hour holds each of them. */
  val everyKindOften: Mix = Mix.of(RunKind.planted.map(_ -> 0.08).toMap).get

  val night: Hour = hour("2026120103")
  val afternoon: Hour = hour("2026120113")

  def hour(text: String): Hour = Hour.parse(text).get

  def runsOf(hour: Hour, seed: Long = seed, peak: Int = peak, mix: Mix = everyKindOften): Vector[GeneratedRun] =
    HourRuns.of(seed, hour, peak, mix).toVector

  def text(payload: Option[Array[Byte]]): String = new String(payload.get, UTF_8)

  /** A row as text, because a run holds arrays and arrays are equal only to themselves. */
  def shown(row: ExportRow): String =
    s"${shown(row.run)} ${row.person} ${row.note}"

  def shown(run: RecordedRun): String =
    def payload(bytes: Option[Array[Byte]]) = bytes.map(new String(_, UTF_8))
    s"${run.runId} ${run.taskType} ${run.state} ${run.recordedAt} ${payload(run.input)} ${payload(run.calls)} ${payload(run.output)}"

  /** Hands a recorded run to an adapter, as the engine does. */
  def replayThrough(adapter: ReplayAdapter[?], run: RecordedRun): String = adapter match
    case typed: ReplayAdapter[input] => typed.replay(typed.input(text(run.input)), new FromRecording(text(run.calls)))

  final class Unrecorded(val call: String) extends RuntimeException

  /** Answers from a run's recorded calls: the first one not yet answered that asked the same, trace id aside. */
  final class FromRecording(calls: String) extends RecordedCalls:
    private var unanswered = parse(calls).flatMap(_.as[Vector[Call]]).toTry.get

    def answer(service: String, operation: String, request: String): String =
      val asked = Call(service, operation, parse(request).toTry.get, Json.Null)
      unanswered.find(_.asks(asked)) match
        case Some(recorded) =>
          unanswered = unanswered.filterNot(_ eq recorded)
          recorded.response.noSpaces
        case None => throw new Unrecorded(s"$service.$operation")

  private final case class Call(service: String, operation: String, request: Json, response: Json) derives Decoder:
    def asks(other: Call): Boolean =
      service == other.service && operation == other.operation && withoutTraceId(request) == withoutTraceId(
        other.request
      )

  private def withoutTraceId(request: Json): Json = request.mapObject(_.remove("traceId"))
