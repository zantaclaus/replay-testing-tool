package replay.tool.database

import doobie.Meta
import replay.domain.{Commit, Digest, Hour, ReasonKind}

/** How hours, commits, digests and fixed words are stored: as the text their JSON has. Each set of fixed words of the
  * tool says beside its own definition that it is stored this way; the ones here belong to the shared vocabulary.
  */
object StoredWords:

  def fixedWord[A](values: Iterable[A])(word: A => String): Meta[A] =
    val byWord = values.map(value => word(value) -> value).toMap
    Meta[String].tiemap(byWord.get(_).toRight("not one of the fixed words"))(word)

  given Meta[Hour] = Meta[String].tiemap(Hour.parse(_).toRight("not an hour"))(_.text)
  given Meta[Commit] = Meta[String].tiemap(Commit.parse(_).toRight("not a commit"))(_.text)
  given Meta[Digest] = Meta[String].tiemap(Digest.parse(_).toRight("not a digest"))(_.text)
  given Meta[ReasonKind] = fixedWord(ReasonKind.values)(_.word)
