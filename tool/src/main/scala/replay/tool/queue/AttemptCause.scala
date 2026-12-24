package replay.tool.queue

import doobie.Meta
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords

/** How an attempt ended.
  *
  * @param countsAsFailed
  *   whether it uses up one of the hour's `REPLAY_HOUR_ATTEMPTS`
  */
enum AttemptCause(val word: String, val countsAsFailed: Boolean):
  case Saved extends AttemptCause("saved", countsAsFailed = false)
  case HourFailed extends AttemptCause("hour failed", countsAsFailed = true)
  case JvmLost extends AttemptCause("jvm lost", countsAsFailed = true)
  case LeaseLost extends AttemptCause("lease lost", countsAsFailed = true)

  /** The instance was shutting down and gave the hour back. */
  case Released extends AttemptCause("released", countsAsFailed = false)
  case Stopped extends AttemptCause("stopped", countsAsFailed = false)

object AttemptCause:
  given Codec[AttemptCause] = FixedWord.codec(values)(_.word)
  given Meta[AttemptCause] = StoredWords.fixedWord(values)(_.word)
