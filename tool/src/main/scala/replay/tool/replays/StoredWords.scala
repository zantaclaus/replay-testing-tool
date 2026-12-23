package replay.tool.replays

import doobie.{Get, Put}
import replay.domain.Hour
import replay.tool.queue.{AttemptCause, HourFailureCause, HourStatus}

/** Hours and fixed words are stored as the text their JSON has. */
private[replays] object StoredWords:

  private def word[A](values: Iterable[A])(word: A => String): Get[A] =
    val byWord = values.map(value => word(value) -> value).toMap
    Get[String].temap(byWord.get(_).toRight("not one of the fixed words"))

  given Get[Hour] = Get[String].temap(Hour.parse(_).toRight("not an hour"))
  given Put[Hour] = Put[String].contramap(_.text)

  given Get[ReplayStatus] = word(ReplayStatus.values)(_.word)
  given Put[ReplayStatus] = Put[String].contramap(_.word)
  given Get[ReplayFailure] = word(ReplayFailure.values)(_.word)
  given Get[HourStatus] = word(HourStatus.values)(_.word)
  given Get[HourFailureCause] = word(HourFailureCause.all)(_.word)
  given Get[AttemptCause] = word(AttemptCause.values)(_.word)
