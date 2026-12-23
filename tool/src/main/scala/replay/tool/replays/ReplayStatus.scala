package replay.tool.replays

import io.circe.Codec
import replay.domain.FixedWord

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
