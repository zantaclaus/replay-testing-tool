package replay.domain

object Fixtures:

  def hour(text: String): Hour = Hour.parse(text).get

  def call(service: String, operation: String): CallName = CallName.parse(service, operation).get

  def path(text: String): Path = Path.parse(text).get

  def pattern(text: String): RulePattern = RulePattern.parse(text).get

  def changed(pathText: String): Difference = Difference(path(pathText), DifferenceKind.Changed)

  def rule(kind: RuleKind, patternText: String): Rule = Rule(kind, pattern(patternText), approved = true, "agreed")
