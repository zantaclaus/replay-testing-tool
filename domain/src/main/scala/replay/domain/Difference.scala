package replay.domain

import io.circe.Codec

/** One path where the new output or request is not what was recorded. It has a kind and never a value. */
final case class Difference(path: Path, kind: DifferenceKind) derives Codec.AsObject

object Difference:
  given Ordering[Difference] = Ordering.by(difference => (difference.path, difference.kind.ordinal))
