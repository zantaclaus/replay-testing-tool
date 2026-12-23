package replay.tool.speedtest

import io.circe.Codec
import replay.domain.FixedWord

enum SpeedTestStatus(val word: String):
  case Running extends SpeedTestStatus("running")
  case Done extends SpeedTestStatus("done")
  case Failed extends SpeedTestStatus("failed")

object SpeedTestStatus:
  given Codec[SpeedTestStatus] = FixedWord.codec(values)(_.word)
