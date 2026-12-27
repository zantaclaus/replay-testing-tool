package replay.tool.report

import io.circe.Codec
import replay.domain.Hour
import replay.tool.queue.{HourFailureCause, HourStatus}
import replay.tool.vocabulary.Totals

import java.time.Instant

/** How one hour of the replay ended.
  *
  * @param attempts
  *   how often the hour was claimed
  * @param replayMillis
  *   from the first run to the last, of the attempt that was saved
  * @param startedAt
  *   when the hour was first claimed
  */
final case class ReportHour(
    hour: Hour,
    status: HourStatus,
    failure: Option[HourFailureCause],
    attempts: Int,
    totals: Totals,
    replayMillis: Option[Long],
    startedAt: Option[Instant],
    finishedAt: Option[Instant]
) derives Codec.AsObject
