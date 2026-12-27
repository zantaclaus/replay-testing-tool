package replay.tool.vocabulary

import doobie.Meta
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords

/** Why a replay ended `failed`. */
enum ReplayFailure(val word: String):
  case NoHourFinished extends ReplayFailure("no hour finished")

  /** The report could not be built. The counts of each hour are still shown. */
  case FinalizeFailed extends ReplayFailure("finalize failed")

object ReplayFailure:
  given Codec[ReplayFailure] = FixedWord.codec(values)(_.word)
  given Meta[ReplayFailure] = StoredWords.fixedWord(values)(_.word)
