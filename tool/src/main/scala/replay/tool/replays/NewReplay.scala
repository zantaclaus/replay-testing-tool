package replay.tool.replays

import replay.domain.Hour
import replay.tool.images.ImagePin

import java.util.UUID

/** A request that passed every check, with its image pinned and its defaults filled in. */
final private[replays] case class NewReplay(
    id: UUID,
    handler: String,
    image: ImagePin,
    from: Hour,
    to: Hour,
    lanes: Int,
    coverage: Boolean
)
