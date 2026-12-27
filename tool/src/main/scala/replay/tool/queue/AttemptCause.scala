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

  /** The hour was never replayed, and that was not the hour's fault: the registry or the bucket did not answer, or this
    * instance got no replay JVM up. The failure says which.
    */
  case NotReplayed extends AttemptCause("not replayed", countsAsFailed = false)

  /** The hour was replayed and the database refused what it gave. */
  case NotSaved extends AttemptCause("not saved", countsAsFailed = true)
  case JvmLost extends AttemptCause("jvm lost", countsAsFailed = true)
  case LeaseLost extends AttemptCause("lease lost", countsAsFailed = true)

  /** The instance was shutting down and gave the hour back. */
  case Released extends AttemptCause("released", countsAsFailed = false)
  case Stopped extends AttemptCause("stopped", countsAsFailed = false)

object AttemptCause:
  given Codec[AttemptCause] = FixedWord.codec(values)(_.word)
  given Meta[AttemptCause] = StoredWords.fixedWord(values)(_.word)
