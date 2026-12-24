package replay.tool.queue

import doobie.Meta
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords

/** `queued → running → finished | failed | stopped`. */
enum HourStatus(val word: String):
  case Queued extends HourStatus("queued")
  case Running extends HourStatus("running")
  case Finished extends HourStatus("finished")
  case Failed extends HourStatus("failed")
  case Stopped extends HourStatus("stopped")

object HourStatus:
  given Codec[HourStatus] = FixedWord.codec(values)(_.word)
  given Meta[HourStatus] = StoredWords.fixedWord(values)(_.word)
