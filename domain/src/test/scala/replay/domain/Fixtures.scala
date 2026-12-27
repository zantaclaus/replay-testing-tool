package replay.domain

object Fixtures:

  def hour(text: String): Hour = Hour.parse(text).get

  def call(service: String, operation: String): CallName = CallName.parse(service, operation).get

  def path(text: String): Path = Path.read(text).get

  def pattern(text: String): RulePattern = RulePattern.parse(text).get

  def changed(pathText: String): Difference = Difference(path(pathText), DifferenceKind.Changed)

  def rule(kind: RuleKind, patternText: String): Rule = Rule(kind, pattern(patternText), approved = true, "agreed")

  /** The commit that starts with these hex characters and is zeros from there on. */
  def commit(start: String): Commit = Commit.parse(start.padTo(40, '0')).get

  def digest(character: Char): Digest = Digest.parse("sha256:" + character.toString * 64).get

  def pullRequest(number: Int): PullRequest = PullRequest.parse(number.toString).get
