package replay.tool.replays

import io.circe.Codec
import replay.domain.Hour

/** The request to replay one handler of one image over a range of hours.
  *
  * @param image
  *   a commit of 8 to 40 hex characters, a `PR-<n>` tag, or a pin `<commit>@<digest>`
  * @param to
  *   the last hour replayed
  * @param lanes
  *   the instance's own number when left out
  * @param coverage
  *   measured when left out
  */
final case class StartReplay(
    image: String,
    handler: String,
    from: Hour,
    to: Hour,
    lanes: Option[Int],
    coverage: Option[Boolean]
) derives Codec.AsObject
