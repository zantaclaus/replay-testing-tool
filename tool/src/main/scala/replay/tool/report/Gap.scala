package replay.tool.report

import io.circe.Codec

/** Lines next to each other that did not fully run, all in the same way. The source view marks each line from these. */
final case class Gap(lines: LineRange, kind: GapKind) derives Codec.AsObject
