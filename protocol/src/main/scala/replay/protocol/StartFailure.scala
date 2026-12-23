package replay.protocol

import io.circe.Codec
import replay.domain.FixedWord

/** Why the engine cannot replay any hour of its replay. Never retried. */
enum StartFailure(val word: String):
  case AdapterNotLoaded extends StartFailure("adapter not loaded")

  /** The image was built against a newer adapter-api than this engine has. */
  case AdapterApiUnsupported extends StartFailure("adapter-api unsupported")

object StartFailure:
  given Codec[StartFailure] = FixedWord.codec(values)(_.word)
