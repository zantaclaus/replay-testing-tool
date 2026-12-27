package replay.tool.vocabulary

import doobie.Meta
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords

/** `queued → running → finalizing → done | failed`, and `stopped` from `queued` or `running`. */
enum ReplayStatus(val word: String):
  case Queued extends ReplayStatus("queued")
  case Running extends ReplayStatus("running")
  case Finalizing extends ReplayStatus("finalizing")
  case Done extends ReplayStatus("done")
  case Failed extends ReplayStatus("failed")
  case Stopped extends ReplayStatus("stopped")

object ReplayStatus:
  given Codec[ReplayStatus] = FixedWord.codec(values)(_.word)
  given Meta[ReplayStatus] = StoredWords.fixedWord(values)(_.word)
