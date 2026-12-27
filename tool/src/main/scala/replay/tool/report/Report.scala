package replay.tool.report

import io.circe.Codec
import replay.tool.vocabulary.{ReportWarning, Totals}

/** What a replay found, built once when all its hours have ended and stored with the replay. It speaks for the hours
  * that finished; `hours` says which those are.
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
    warnings: List[ReportWarning]
) derives Codec.AsObject
