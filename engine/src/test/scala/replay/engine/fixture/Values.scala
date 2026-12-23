package replay.engine.fixture

import io.circe.Json
import io.circe.parser.parse
import replay.domain.{CallName, Difference, Rule, RuleKind, RulePattern}

object Values:

  def json(text: String): Json = parse(text).fold(failure => throw new AssertionError(failure), identity)

  def call(service: String, operation: String): CallName = CallName.parse(service, operation).get

  def pattern(text: String): RulePattern = RulePattern.parse(text).get

  def approved(kind: RuleKind, patternText: String): Rule = Rule(kind, pattern(patternText), approved = true, "agreed")

  def proposed(kind: RuleKind, patternText: String): Rule =
    Rule(kind, pattern(patternText), approved = false, "to be agreed")

  /** A difference as a test states it: `state:/total changed`. */
  def shown(difference: Difference): String = s"${difference.path.text} ${difference.kind.word}"

  def shown(differences: Iterable[Difference]): List[String] = differences.map(shown).toList.sorted
