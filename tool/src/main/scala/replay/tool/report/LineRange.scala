package replay.tool.report

import io.circe.Codec

/** Lines `first` to `last` of a file, both included, counted from 1. */
final case class LineRange(first: Int, last: Int) derives Codec.AsObject
