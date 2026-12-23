package replay.tool.report

import io.circe.Codec
import replay.domain.Rule

/** A rule and the number of runs it applied to. For a proposed rule, the runs it would apply to. */
final case class RuleRuns(rule: Rule, runs: Long) derives Codec.AsObject
