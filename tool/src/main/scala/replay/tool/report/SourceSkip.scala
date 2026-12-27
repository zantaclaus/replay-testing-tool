package replay.tool.report

import io.circe.Codec
import replay.domain.FixedWord

/** Why the source text of a measured file was not kept. */
enum SourceSkip(val word: String):
  case NotUnderSources extends SourceSkip("not under sources")

  /** Coverage names a file by its package and name, so the lines of all of them are counted as one file's. */
  case SeveralFiles extends SourceSkip("in several source roots")
  case NotUtf8 extends SourceSkip("not utf-8")
  case TooLarge extends SourceSkip("over 512 KB")
  case LineTooLong extends SourceSkip("line over 4096")
  case LooksLikeCredential extends SourceSkip("looks like a credential")

object SourceSkip:
  given Codec[SourceSkip] = FixedWord.codec(values)(_.word)
