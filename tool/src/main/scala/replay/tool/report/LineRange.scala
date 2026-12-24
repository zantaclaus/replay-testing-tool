package replay.tool.report

import io.circe.Codec

/** Lines `first` to `last` of a file, both included, counted from 1. */
final case class LineRange(first: Int, last: Int) derives Codec.AsObject:

  def size: Int = last - first + 1

  /** Whether the range lies after line `before` and ahead of line `after`. */
  def liesBetween(before: Int, after: Int): Boolean = before < first && last < after
