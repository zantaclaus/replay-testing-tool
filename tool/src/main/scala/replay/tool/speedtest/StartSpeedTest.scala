package replay.tool.speedtest

import io.circe.Codec
import replay.domain.Hour

/** The request to read one hour from one source, count it and drop it. */
final case class StartSpeedTest(source: SpeedTestSource, hour: Hour) derives Codec.AsObject
