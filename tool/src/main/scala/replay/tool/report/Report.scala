package replay.tool.report

import io.circe.Codec
import replay.tool.replays.Totals

/** What a replay found, built once when all its hours have ended and stored with the replay. It speaks for the hours
  * that finished; the sign-off says whether that is all of them.
  *
  * @param groups
  *   by run count, largest first, then by reason
  * @param rules
  *   every rule of the adapter, also those no run hit
  * @param warnings
  *   why coverage was not measured, when that is so
  */
final case class Report(
    totals: Totals,
    groups: List[Group],
    rules: List[RuleRuns],
    hours: List[ReportHour],
    coverage: Coverage,
    signOff: SignOff,
    warnings: List[ReportWarning]
) derives Codec.AsObject
