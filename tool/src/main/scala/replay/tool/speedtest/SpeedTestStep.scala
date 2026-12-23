package replay.tool.speedtest

import io.circe.Codec
import replay.domain.FixedWord

/** The timed steps of a speed test: `connect`, `query` and `fetch` for the warehouse; `list`, `download` and `decode`
  * for S3.
  */
enum SpeedTestStep(val word: String):
  case Connect extends SpeedTestStep("connect")
  case Query extends SpeedTestStep("query")
  case Fetch extends SpeedTestStep("fetch")
  case ListFiles extends SpeedTestStep("list")
  case Download extends SpeedTestStep("download")
  case Decode extends SpeedTestStep("decode")

object SpeedTestStep:
  given Codec[SpeedTestStep] = FixedWord.codec(values)(_.word)
