package replay.engine.compare

import replay.domain.{Difference, Rule, RulePattern}

/** What the rules make of one run's differences.
  *
  * @param left
  *   the differences no approved rule dropped
  * @param unexplained
  *   those of `left` no approved `expected` rule accepts
  * @param accepting
  *   the patterns of the approved `expected` rules that accepted a difference
  * @param applied
  *   every rule that applied in this run; a proposed rule is among them when it would have
  */
private[engine] final case class Judgement(
    left: List[Difference],
    unexplained: List[Difference],
    accepting: List[RulePattern],
    applied: List[Rule]
)
