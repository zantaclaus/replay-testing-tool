package replay.protocol

import io.circe.Codec
import replay.domain.FixedWord

/** Why the engine could not replay an hour. Only these words can be sent; there is no free text. */
enum HourFailure(val word: String, val retryable: Boolean):
  /** The hour's folder is missing or holds no data file. */
  case NoExport extends HourFailure("no export", retryable = false)

  /** The footer of a data file cannot be read. */
  case UnreadableExport extends HourFailure("unreadable export", retryable = false)

  /** S3 did not answer, or not in time. */
  case BucketUnreachable extends HourFailure("bucket unreachable", retryable = true)

  /** More threads were abandoned after timeouts than there are lanes. The engine halts after sending this. */
  case LanesExhausted extends HourFailure("lanes exhausted", retryable = true)

object HourFailure:
  given Codec[HourFailure] = FixedWord.codec(values)(_.word)
