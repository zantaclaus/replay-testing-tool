package replay.tool.queue

import io.circe.Codec
import replay.domain.FixedWord

/** `queued → running → finished | failed | stopped`. */
enum HourStatus(val word: String):
  case Queued extends HourStatus("queued")
  case Running extends HourStatus("running")
  case Finished extends HourStatus("finished")
  case Failed extends HourStatus("failed")
  case Stopped extends HourStatus("stopped")

object HourStatus:
  given Codec[HourStatus] = FixedWord.codec(values)(_.word)
