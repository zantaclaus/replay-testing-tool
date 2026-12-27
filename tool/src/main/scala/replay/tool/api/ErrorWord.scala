package replay.tool.api

import io.circe.Codec
import org.http4s.Status
import replay.domain.FixedWord

/** Every way a request can fail, as the fixed words of the error body and the HTTP status that goes with them. */
enum ErrorWord(val word: String, val status: Status):
  /** The body is not JSON or not sent as JSON, or a field or query parameter is missing or not what it must be. */
  case InvalidRequest extends ErrorWord("invalid request", Status.BadRequest)
  case FromAfterTo extends ErrorWord("from after to", Status.BadRequest)
  case TooManyHours extends ErrorWord("more than 31 days", Status.BadRequest)
  case InvalidImageReference extends ErrorWord("invalid image reference", Status.BadRequest)
  case AmbiguousCommit extends ErrorWord("ambiguous commit", Status.BadRequest)
  case NotAReplayImage extends ErrorWord("not a replay image", Status.BadRequest)
  case HandlerNotInImage extends ErrorWord("handler not in image", Status.BadRequest)
  case AdapterApiUnsupported extends ErrorWord("adapter-api unsupported", Status.BadRequest)

  /** A POST that a page of another site made a browser send. */
  case CrossSiteRequest extends ErrorWord("cross-site request", Status.Forbidden)
  case UnknownImage extends ErrorWord("unknown image", Status.NotFound)
  case UnknownReplay extends ErrorWord("unknown replay", Status.NotFound)
  case UnknownSourceFile extends ErrorWord("unknown source file", Status.NotFound)
  case UnknownSpeedTest extends ErrorWord("unknown speed test", Status.NotFound)
  case NotFound extends ErrorWord("not found", Status.NotFound)
  case ReplayEnded extends ErrorWord("replay already ended", Status.Conflict)
  case SpeedTestRunning extends ErrorWord("speed test already running", Status.Conflict)
  case InternalError extends ErrorWord("internal error", Status.InternalServerError)
  case RegistryFailed extends ErrorWord("registry failed", Status.BadGateway)
  case NotReady extends ErrorWord("not ready", Status.ServiceUnavailable)

object ErrorWord:
  given Codec[ErrorWord] = FixedWord.codec(values)(_.word)
