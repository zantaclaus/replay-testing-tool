package replay.engine.hour

import replay.recording.PositionedRun

/** Some runs of one hour, replayed by one lane from first to last. */
private[engine] final case class Batch(hour: HourInFlight, runs: Vector[PositionedRun])
