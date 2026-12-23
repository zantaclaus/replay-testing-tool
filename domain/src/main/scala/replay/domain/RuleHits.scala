package replay.domain

import io.circe.{Codec, Decoder, Encoder}

/** For each rule, the number of runs in which it applied. A rule is known by its kind and pattern. */
final case class RuleHits private (runs: Map[(RuleKind, RulePattern), Long]):

  def of(rule: Rule): Long = runs.getOrElse((rule.kind, rule.pattern), 0L)

  def +(other: RuleHits): RuleHits =
    RuleHits(other.runs.foldLeft(runs) { case (sum, (rule, more)) =>
      sum.updatedWith(rule)(had => Some(had.getOrElse(0L) + more))
    })

object RuleHits:

  val none: RuleHits = RuleHits(Map.empty)

  /** The hits of one run: each rule that applied in it, once. */
  def oneRun(applied: Iterable[Rule]): RuleHits = RuleHits(applied.map(rule => (rule.kind, rule.pattern) -> 1L).toMap)

  private final case class Entry(kind: RuleKind, pattern: RulePattern, runs: Long) derives Codec.AsObject

  given Codec[RuleHits] = Codec.from(
    Decoder[List[Entry]].map(entries =>
      RuleHits(entries.map(entry => (entry.kind, entry.pattern) -> entry.runs).toMap)
    ),
    Encoder[List[Entry]].contramap: hits =>
      hits.runs.toList
        .map { case ((kind, pattern), runs) => Entry(kind, pattern, runs) }
        .sortBy(entry => (entry.pattern, entry.kind.ordinal))
  )
