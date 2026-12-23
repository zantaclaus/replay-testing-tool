package replay.tool.health

import io.circe.Codec
import replay.domain.FixedWord

/** What one look at a dependency found. */
enum DependencyState(val word: String):
  case Ok extends DependencyState("ok")

  /** It did not answer within the time a check may take. */
  case Slow extends DependencyState("slow")
  case Down extends DependencyState("down")

object DependencyState:
  given Codec[DependencyState] = FixedWord.codec(values)(_.word)
