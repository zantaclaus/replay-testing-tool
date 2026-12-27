package replay.protocol

import io.circe.Codec
import replay.domain.FixedWord

/** Why the engine could not replay an hour. Only these words can be sent; there is no free text. */
enum HourFailure(val word: String):
  /** The hour's folder is missing or holds no data file. */
  case NoExport extends HourFailure("no export")

  /** A data file cannot be read: its footer, its columns or its pages. */
  case UnreadableExport extends HourFailure("unreadable export")

  /** S3 did not answer, or not in time. */
  case BucketUnreachable extends HourFailure("bucket unreachable")

  /** More threads were abandoned after timeouts than there are lanes. The engine halts after sending this. */
  case LanesExhausted extends HourFailure("lanes exhausted")

object HourFailure:
  given Codec[HourFailure] = FixedWord.codec(values)(_.word)
