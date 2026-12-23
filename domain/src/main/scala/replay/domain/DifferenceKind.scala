package replay.domain

import io.circe.Codec

enum DifferenceKind(val word: String):
  /** Recorded, but not produced by the new code. */
  case Missing extends DifferenceKind("missing")

  /** Produced by the new code, but not recorded. */
  case Added extends DifferenceKind("added")

  /** The value differs. */
  case Changed extends DifferenceKind("changed")

  /** The JSON type differs. */
  case Type extends DifferenceKind("type")

object DifferenceKind:
  given Codec[DifferenceKind] = FixedWord.codec(values)(_.word)
