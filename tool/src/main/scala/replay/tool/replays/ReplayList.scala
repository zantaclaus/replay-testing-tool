package replay.tool.replays

import io.circe.Codec

/** The latest replays, newest first. */
final case class ReplayList(replays: List[ReplaySummary]) derives Codec.AsObject
