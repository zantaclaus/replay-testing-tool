package replay.tool.speedtest

import io.circe.Codec
import replay.domain.FixedWord

enum SpeedTestSource(val word: String):
  case Warehouse extends SpeedTestSource("warehouse")
  case S3 extends SpeedTestSource("s3")

object SpeedTestSource:
  given Codec[SpeedTestSource] = FixedWord.codec(values)(_.word)
