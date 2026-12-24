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

object Description:

  /** Whether an adapter may give this as its handler's name: whatever a rule pattern may name. */
  def isHandlerName(text: String): Boolean = Name.hasShape(text)
