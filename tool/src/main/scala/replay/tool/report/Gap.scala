package replay.tool.report

import io.circe.Codec

/** Lines next to each other that did not fully run, all in the same way. The source view marks each line from these;
  * the sign-off measures [[CoverageFile.longestGap]], which a line without code does not split.
  */
final case class Gap(lines: LineRange, kind: GapKind) derives Codec.AsObject
