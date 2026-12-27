package replay.tool.replays

import io.circe.Codec

/** The latest replays that were asked for, newest first.
  *
  * @param more
  *   whether there are older ones that the list leaves out
  */
final case class ReplayList(replays: List[ReplaySummary], more: Boolean) derives Codec.AsObject
