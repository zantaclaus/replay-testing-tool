package replay.tool.queue

import doobie.{Fragment, Meta}
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords

/** `queued → running → finished | failed | stopped`. */
enum HourStatus(val word: String):
  case Queued extends HourStatus("queued")
  case Running extends HourStatus("running")
  case Finished extends HourStatus("finished")
  case Failed extends HourStatus("failed")
  case Stopped extends HourStatus("stopped")

  /** The word written into the statement, where every other place binds it. A predicate that must match the partial
    * index `replay_hour_queued` or `replay_hour_running` is written this way: the planner is sure to use the index only
    * when it reads the word, because a prepared statement may be planned once for any value.
    */
  def inStatement: Fragment = Fragment.const(s"'$word'")

object HourStatus:
  given Codec[HourStatus] = FixedWord.codec(values)(_.word)
  given Meta[HourStatus] = StoredWords.fixedWord(values)(_.word)
