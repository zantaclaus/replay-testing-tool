package replay.tool.report

/** What the coverage of a replay came to, and why it was not measured when it was on and is not. */
final case class CoverageOutcome(coverage: Coverage, warnings: List[ReportWarning])
