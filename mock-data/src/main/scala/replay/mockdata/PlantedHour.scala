package replay.mockdata

import io.circe.syntax.*
import io.circe.{Encoder, Json}
import replay.domain.{Hour, Reason, Verdict}

/** What was planted in one hour, and what each replay of the sample handler will report for it.
  *
  * @param planted
  *   runs per `Planted.word`
  * @param changes
  *   clean `allocate-order` runs that trigger each change of v2; a run may trigger several
  * @param expected
  *   per replay, the runs per reason, with the Match runs under None
  */
private[mockdata] final case class PlantedHour(
    hour: Hour,
    runs: Long,
    planted: Map[String, Long],
    changes: Map[PlantedChange, Long],
    expected: Map[SampleReplay, Map[Option[Reason], Long]]
):

  import PlantedHour.plusOne

  def +(run: Planted): PlantedHour =
    val triggered = run match
      case Planted.Allocation(changes) => changes
      case _ => Set.empty
    copy(
      runs = runs + 1,
      planted = planted.plusOne(run.word),
      changes = triggered.foldLeft(changes)(_.plusOne(_)),
      expected = expected.map((replay, outcomes) => replay -> outcomes.plusOne(Oracle.reason(replay, run)))
    )

private[mockdata] object PlantedHour:

  def empty(hour: Hour): PlantedHour =
    PlantedHour(hour, 0, Map.empty, Map.empty, SampleReplay.all.map(_ -> Map.empty).toMap)

  extension [K](counts: Map[K, Long])
    private def plusOne(key: K): Map[K, Long] = counts.updatedWith(key)(count => Some(count.getOrElse(0L) + 1))

  /** One line of a replay's expected report: the Match runs, or the group of a reason. */
  private def outcome(reason: Option[Reason], runs: Long): Json =
    Json
      .obj(
        "verdict" -> reason.fold(Verdict.Match)(_.verdict).asJson,
        "reason" -> reason.asJson,
        "runs" -> runs.asJson
      )
      .dropNullValues

  private def expectation(replay: SampleReplay, outcomes: Map[Option[Reason], Long]): Json =
    val asTheReportSorts = outcomes.toList.sortBy: (reason, runs) =>
      (reason.isDefined, -runs, reason.map(_.kind.ordinal), reason.map(_.detail))
    Json.obj(
      "image" -> replay.image.tag.asJson,
      "handler" -> replay.handler.name.asJson,
      "outcomes" -> asTheReportSorts.map(outcome).asJson
    )

  given Encoder[PlantedHour] = Encoder.instance: hour =>
    Json.obj(
      "hour" -> hour.hour.asJson,
      "runs" -> hour.runs.asJson,
      "planted" -> Json.fromFields(hour.planted.toList.sorted.map((word, runs) => word -> runs.asJson)),
      "changes" -> Json.fromFields(
        PlantedChange.values.map(change => change.word -> hour.changes.getOrElse(change, 0L).asJson)
      ),
      "expected" -> SampleReplay.all.map(replay => expectation(replay, hour.expected(replay))).asJson
    )
