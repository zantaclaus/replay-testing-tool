package replay.tool.replays

import replay.tool.images.ImagePin

/** What a replay replays, and how: all that its replay JVM and its coverage are made from. */
final case class ReplaySubject(handler: String, image: ImagePin, lanes: Int, coverage: Boolean)
