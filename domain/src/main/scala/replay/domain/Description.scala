package replay.domain

import io.circe.Codec

/** What an adapter says about itself. Read from the image once, without replaying a run. */
final case class Description(
    handler: String,
    taskTypes: Set[String],
    states: Set[String],
    coverage: CoverageScope,
    rules: List[Rule]
) derives Codec.AsObject
