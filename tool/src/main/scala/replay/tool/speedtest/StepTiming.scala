package replay.tool.speedtest

import io.circe.Codec

final case class StepTiming(step: SpeedTestStep, millis: Long) derives Codec.AsObject
