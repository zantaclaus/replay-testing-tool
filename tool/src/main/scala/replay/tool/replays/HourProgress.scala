package replay.tool.replays

import io.circe.Codec
import replay.domain.Hour
import replay.tool.queue.{HourFailureCause, HourStatus}
import replay.tool.vocabulary.Totals

import java.time.Instant

/** One hour of a replay as it stands now, read from the queue so that every instance gives the same answer.
  *
  * @param attempt
  *   the number of the latest attempt; 0 before the first
  * @param runsTotal
  *   known once the hour's attempt has counted its runs
  * @param totals
  *   all zero until the hour has finished
  * @param claimedAt
  *   when the latest attempt began
  */
final case class HourProgress(
    hour: Hour,
    status: HourStatus,
    failure: Option[HourFailureCause],
    attempt: Int,
    runsDone: Long,
    runsTotal: Option[Long],
    totals: Totals,
    claimedAt: Option[Instant],
    finishedAt: Option[Instant]
) derives Codec.AsObject
