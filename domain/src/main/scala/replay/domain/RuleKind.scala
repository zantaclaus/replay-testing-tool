package replay.domain

import io.circe.Codec

enum RuleKind(val word: String):
  /** Drops every difference at or under the path, also when matching calls. */
  case Ignore extends RuleKind("ignore")

  /** Drops `changed` and `type`: only presence is compared. */
  case Presence extends RuleKind("presence")

  /** Drops `changed`, also when matching calls. Keeps `type`, `missing` and `added`. */
  case Mask extends RuleKind("mask")

  /** Accepts the differences at the path: the run can be an Expected mismatch. */
  case Expected extends RuleKind("expected")

object RuleKind:
  given Codec[RuleKind] = FixedWord.codec(values)(_.word)
