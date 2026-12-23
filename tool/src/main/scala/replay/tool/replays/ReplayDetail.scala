package replay.tool.replays

import io.circe.Codec
import replay.tool.report.Report

/** One replay: where it stands, each of its hours, and its report once it has one. */
final case class ReplayDetail(replay: ReplaySummary, hours: List[HourProgress], report: Option[Report])
    derives Codec.AsObject
