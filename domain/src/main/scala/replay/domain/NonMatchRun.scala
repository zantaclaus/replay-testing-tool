package replay.domain

import io.circe.Codec

/** A replayed run that is not a Match. The run id is the only recorded value it holds. */
final case class NonMatchRun(position: Position, runId: String, reason: Reason, differences: Differences)
    derives Codec.AsObject
