package replay.domain

import io.circe.Codec

/** The outcome of one replayed run. */
enum Verdict(val word: String):
  case Match extends Verdict("match")
  case ExpectedMismatch extends Verdict("expected mismatch")
  case Mismatch extends Verdict("mismatch")
  case CouldNotReplay extends Verdict("couldn't replay")

object Verdict:
  given Codec[Verdict] = FixedWord.codec(values)(_.word)
