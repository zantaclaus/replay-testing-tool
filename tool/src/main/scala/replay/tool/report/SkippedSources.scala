package replay.tool.report

import io.circe.Codec

final case class SkippedSources(reason: SourceSkip, files: Int) derives Codec.AsObject
