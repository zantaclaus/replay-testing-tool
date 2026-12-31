package replay.tool.report

import io.circe.Codec

/** Lines of code by what the replay did with them. A line that holds no code, or only methods scalac adds to a case
  * class or an object, is not counted.
  *
  * @param partlyCovered
  *   lines of which some branches never ran
  */
final case class LineCounts(covered: Int, partlyCovered: Int, missed: Int) derives Codec.AsObject
