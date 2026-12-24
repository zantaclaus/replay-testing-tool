package replay.tool.speedtest

import io.circe.Codec
import replay.domain.FixedWord

enum SpeedTestFailure(val word: String):
  /** The instance that ran the test stopped renewing it. */
  case InstanceLost extends SpeedTestFailure("instance lost")
  case NoExport extends SpeedTestFailure("no export")
  case UnreadableExport extends SpeedTestFailure("unreadable export")
  case BucketUnreachable extends SpeedTestFailure("bucket unreachable")
  case WarehouseUnreachable extends SpeedTestFailure("warehouse unreachable")
  case QueryTimeout extends SpeedTestFailure("query timeout")

  /** Named after the setting that holds the budget. */
  case FileOverBudget extends SpeedTestFailure("file larger than memory budget (SPEED_TEST_MEMORY_BUDGET)")

  /** The read broke down in a way that has no word of its own. */
  case InternalError extends SpeedTestFailure("internal error")

object SpeedTestFailure:
  given Codec[SpeedTestFailure] = FixedWord.codec(values)(_.word)
