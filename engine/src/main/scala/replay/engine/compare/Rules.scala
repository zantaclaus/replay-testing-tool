package replay.engine.compare

import replay.domain.{Difference, DifferenceKind, Rule, RuleKind}

/** The rules of one adapter. Approved rules change what is left of a run's differences; proposed rules are only
  * counted, against the differences the approved rules left.
  */
private[engine] final class Rules(all: List[Rule]):

  private val (approved, proposed) = all.partition(_.approved)

  private val usedInMatching = approved.filter(rule => rule.kind == RuleKind.Ignore || rule.kind == RuleKind.Mask)

  /** What is left of a request's differences when a recorded call is looked for: a request with nothing left is equal.
    */
  def leftForMatching(found: List[Difference]): List[Difference] =
    found.filterNot(difference => usedInMatching.exists(Rules.drops(_, difference)))

  def judge(found: List[Difference]): Judgement =
    val left = found.filterNot(difference => approved.exists(Rules.drops(_, difference)))
    val accepting = approved.filter(rule => left.exists(Rules.accepts(rule, _)))
    val dropping = approved.filter(rule => found.exists(Rules.drops(rule, _)))
    val wouldApply =
      proposed.filter(rule =>
        left.exists(difference => Rules.drops(rule, difference) || Rules.accepts(rule, difference))
      )
    Judgement(
      left,
      unexplained = left.filterNot(difference => accepting.exists(Rules.accepts(_, difference))),
      accepting.map(_.pattern),
      applied = dropping ++ accepting ++ wouldApply
    )

private object Rules:

  private def drops(rule: Rule, difference: Difference): Boolean = rule.kind match
    case RuleKind.Ignore => rule.pattern.covers(difference.path)
    case RuleKind.Presence =>
      rule.pattern.matches(difference.path) &&
      (difference.kind == DifferenceKind.Changed || difference.kind == DifferenceKind.Type)
    case RuleKind.Mask => rule.pattern.matches(difference.path) && difference.kind == DifferenceKind.Changed
    case RuleKind.Expected => false

  private def accepts(rule: Rule, difference: Difference): Boolean =
    rule.kind == RuleKind.Expected && rule.pattern.matches(difference.path)
