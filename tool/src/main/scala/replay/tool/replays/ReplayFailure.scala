package replay.tool.replays

import io.circe.Codec
import replay.domain.FixedWord

/** Why a replay ended `failed`. */
enum ReplayFailure(val word: String):
  case NoHourFinished extends ReplayFailure("no hour finished")

  /** The report could not be built. The counts of each hour are still shown. */
  case FinalizeFailed extends ReplayFailure("finalize failed")

object ReplayFailure:
  given Codec[ReplayFailure] = FixedWord.codec(values)(_.word)
