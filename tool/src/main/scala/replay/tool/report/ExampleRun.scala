package replay.tool.report

import io.circe.Codec
import replay.domain.Hour

/** A run to look at. The run id is the only recorded value a report holds. */
final case class ExampleRun(hour: Hour, runId: String) derives Codec.AsObject
