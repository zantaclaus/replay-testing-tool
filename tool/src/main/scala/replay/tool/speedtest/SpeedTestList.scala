package replay.tool.speedtest

import io.circe.Codec

/** The latest speed tests, newest first. */
final case class SpeedTestList(speedTests: List[SpeedTest]) derives Codec.AsObject
