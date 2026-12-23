package replay.tool.replays

import io.circe.Codec

/** Where the time of a replay went, per hour and per attempt. Hours no instance has claimed yet are left out. */
final case class ReplayTimings(hours: List[HourAttempts]) derives Codec.AsObject
