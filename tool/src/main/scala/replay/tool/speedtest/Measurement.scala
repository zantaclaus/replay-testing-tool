package replay.tool.speedtest

/** What reading one hour from one source came to.
  *
  * @param steps
  *   the steps that succeeded, in the order they first ran
  * @param counted
  *   the runs read, or why the read ended early
  */
final case class Measurement(steps: List[StepTiming], counted: Either[SpeedTestFailure, RunCount])
