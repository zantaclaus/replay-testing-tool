package replay.tool.report

import io.circe.Codec

/** Lines next to each other that did not fully run, all in the same way. */
final case class Gap(lines: LineRange, kind: GapKind) derives Codec.AsObject
