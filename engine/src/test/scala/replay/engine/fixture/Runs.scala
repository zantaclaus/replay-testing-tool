package replay.engine.fixture

import io.circe.Json
import io.circe.syntax.*
import replay.domain.Position
import replay.engine.fixture.ScriptedAdapter.Ask
import replay.recording.{PositionedRun, RecordedRun}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

/** Recorded runs of the scripted handler. */
object Runs:

  def bytes(text: String): Option[Array[Byte]] = Some(text.getBytes(UTF_8))

  def ask(service: String, operation: String, request: Json = Json.obj()): Ask = Ask(service, operation, request)

  def input(asks: List[Ask], result: Json, ending: String = "return"): Option[Array[Byte]] =
    val asked =
      asks.map(ask => Json.obj("service" := ask.service, "operation" := ask.operation, "request" := ask.request))
    bytes(Json.obj("ask" := asked, "result" := result, "ending" := ending).noSpaces)

  /** What production got for an ask of the scripted handler. */
  def response(ask: Ask): Json = Json.obj("to" := s"${ask.service}.${ask.operation}", "asked" := ask.request)

  def recordedCalls(asks: List[Ask]): Option[Array[Byte]] =
    val calls = asks.map: ask =>
      Json.obj(
        "service" := ask.service,
        "operation" := ask.operation,
        "request" := ask.request,
        "response" := response(ask)
      )
    bytes(Json.fromValues(calls).noSpaces)

  def output(asks: List[Ask], result: Json): Option[Array[Byte]] =
    bytes(Json.obj("answers" := asks.map(response), "result" := result).noSpaces)

  /** A run recorded from the scripted handler as it is now: replaying it is a Match. */
  def faithful(runId: String, asks: List[Ask] = Nil, result: Json = Json.obj()): RecordedRun =
    RecordedRun(
      runId,
      taskType = "scripted",
      state = "DONE",
      recordedAt = Instant.parse("2026-12-01T02:00:00Z"),
      input = input(asks, result),
      calls = recordedCalls(asks),
      output = output(asks, result)
    )

  /** The runs of one data file, each at its row. */
  def positioned(file: Int, runs: Seq[RecordedRun]): Vector[PositionedRun] =
    runs.toVector.zipWithIndex.map((run, row) => PositionedRun(Position(file, row.toLong), run))
