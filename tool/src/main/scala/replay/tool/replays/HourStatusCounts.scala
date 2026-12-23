package replay.tool.replays

import io.circe.Codec

/** How many of a replay's hours are in each status. */
final case class HourStatusCounts(total: Int, queued: Int, running: Int, finished: Int, failed: Int, stopped: Int)
    derives Codec.AsObject
