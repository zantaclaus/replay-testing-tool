package replay.tool.api

import io.circe.Codec
import replay.domain.FixedWord

/** Every way a request can fail, as the fixed words of the error body and the HTTP status that goes with them. */
enum ErrorWord(val word: String, val status: Int):
  /** The body is not JSON, or a field or query parameter is missing or not what it must be. */
  case InvalidRequest extends ErrorWord("invalid request", 400)
  case FromAfterTo extends ErrorWord("from after to", 400)
  case TooManyHours extends ErrorWord("more than 31 days", 400)
  case InvalidLanes extends ErrorWord("lanes not 1 to 64", 400)
  case InvalidImageReference extends ErrorWord("invalid image reference", 400)
  case AmbiguousCommit extends ErrorWord("ambiguous commit", 400)
  case HandlerNotInImage extends ErrorWord("handler not in image", 400)
  case AdapterApiUnsupported extends ErrorWord("adapter-api unsupported", 400)
  case UnknownImage extends ErrorWord("unknown image", 404)
  case UnknownReplay extends ErrorWord("unknown replay", 404)
  case UnknownSourceFile extends ErrorWord("unknown source file", 404)
  case UnknownSpeedTest extends ErrorWord("unknown speed test", 404)
  case NotFound extends ErrorWord("not found", 404)
  case ReplayEnded extends ErrorWord("replay already ended", 409)
  case SpeedTestRunning extends ErrorWord("speed test already running", 409)
  case InternalError extends ErrorWord("internal error", 500)
  case RegistryFailed extends ErrorWord("registry failed", 502)
  case NotReady extends ErrorWord("not ready", 503)

object ErrorWord:
  given Codec[ErrorWord] = FixedWord.codec(values)(_.word)
