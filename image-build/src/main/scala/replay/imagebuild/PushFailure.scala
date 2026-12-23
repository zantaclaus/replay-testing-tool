package replay.imagebuild

/** Why an image did not reach the registry. `step` says what was being asked of it. */
enum PushFailure:
  case Refused(step: String, status: Int)

  /** No answer in time, or no connection. `error` is the class of the exception. */
  case Unreachable(step: String, error: String)

  /** The registry accepted an upload and did not say where to send it. */
  case NoUploadLocation

  def message: String = this match
    case Refused(step, status) => s"the registry answered $status to $step"
    case NoUploadLocation => "the registry started a blob upload without a Location"
    case Unreachable(step, error) => s"the registry did not answer $step: $error"
