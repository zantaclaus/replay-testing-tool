package replay.tool.replays

import io.circe.Codec
import replay.domain.Hour
import replay.tool.images.ImagePin
import replay.tool.vocabulary.{ReplayFailure, ReplayStatus, Totals}

import java.time.Instant
import java.util.UUID

/** A replay without its report, as the list shows it.
  *
  * @param to
  *   the last hour replayed
  * @param startedAt
  *   when its first hour was claimed
  * @param finishedAt
  *   when nothing more will happen to it: its report is stored, or building one was given up
  * @param queuePosition
  *   only while `queued`: 1 is next in line, the replay whose hours are claimed as soon as an instance is free
  * @param totals
  *   of the hours that have finished so far
  */
final case class ReplaySummary(
    id: UUID,
    handler: String,
    image: ImagePin,
    from: Hour,
    to: Hour,
    lanes: Int,
    coverage: Boolean,
    status: ReplayStatus,
    failure: Option[ReplayFailure],
    requestedAt: Instant,
    startedAt: Option[Instant],
    finishedAt: Option[Instant],
    queuePosition: Option[Int],
    hours: HourStatusCounts,
    totals: Totals
) derives Codec.AsObject
