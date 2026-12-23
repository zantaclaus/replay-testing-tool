package replay.tool.report

import io.circe.Codec
import replay.domain.FixedWord

enum GapKind(val word: String):
  /** No part of the lines ran. */
  case Missed extends GapKind("missed")

  /** Some branches of the lines never ran. */
  case PartlyCovered extends GapKind("partly covered")

object GapKind:
  given Codec[GapKind] = FixedWord.codec(values)(_.word)
