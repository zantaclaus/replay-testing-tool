package replay.tool.coverage

import io.circe.Codec

/** The kept source of one measured file. Its lines are numbered from 1, as the coverage of the file numbers them.
  *
  * @param path
  *   as the report's coverage names the file
  */
final case class SourceText(path: String, text: String) derives Codec.AsObject
