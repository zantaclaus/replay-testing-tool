package replay.tool.speedtest

import io.circe.Codec
import replay.domain.Hour

import java.time.Instant
import java.util.UUID

/** One speed test and what it measured. Rows and bytes are counted the same way for both sources, so the same hour
  * gives the same numbers from either.
  *
  * @param steps
  *   in the order they ran; empty while the test runs
  */
final case class SpeedTest(
    id: UUID,
    source: SpeedTestSource,
    hour: Hour,
    status: SpeedTestStatus,
    failure: Option[SpeedTestFailure],
    requestedAt: Instant,
    finishedAt: Option[Instant],
    rows: Option[Long],
    bytes: Option[Long],
    steps: List[StepTiming]
) derives Codec.AsObject
