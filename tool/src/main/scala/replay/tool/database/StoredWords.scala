package replay.tool.database

import doobie.Meta
import replay.domain.{Hour, ReasonKind}
import replay.tool.queue.{AttemptCause, HourFailureCause, HourStatus}
import replay.tool.replays.{ReplayFailure, ReplayStatus}

/** How hours and fixed words are stored: as the text their JSON has. */
object StoredWords:

  def fixedWord[A](values: Iterable[A])(word: A => String): Meta[A] =
    val byWord = values.map(value => word(value) -> value).toMap
    Meta[String].tiemap(byWord.get(_).toRight("not one of the fixed words"))(word)

  given Meta[Hour] = Meta[String].tiemap(Hour.parse(_).toRight("not an hour"))(_.text)
  given Meta[ReplayStatus] = fixedWord(ReplayStatus.values)(_.word)
  given Meta[ReplayFailure] = fixedWord(ReplayFailure.values)(_.word)
  given Meta[HourStatus] = fixedWord(HourStatus.values)(_.word)
  given Meta[HourFailureCause] = fixedWord(HourFailureCause.all)(_.word)
  given Meta[AttemptCause] = fixedWord(AttemptCause.values)(_.word)
  given Meta[ReasonKind] = fixedWord(ReasonKind.values)(_.word)
