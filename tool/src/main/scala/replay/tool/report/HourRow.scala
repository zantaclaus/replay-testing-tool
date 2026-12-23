package replay.tool.report

import replay.domain.RuleHits

/** One hour as the report shows it, with the rule hits it counted; an hour that did not finish counted none. */
private[report] final case class HourRow(hour: ReportHour, ruleHits: Option[RuleHits])
