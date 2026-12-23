package replay.domain

import io.circe.Codec

/** A rule of an adapter, as data. A proposed rule (not approved) is counted and changes no verdict. */
final case class Rule(kind: RuleKind, pattern: RulePattern, approved: Boolean, why: String) derives Codec.AsObject
