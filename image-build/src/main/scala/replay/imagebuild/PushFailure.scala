package replay.imagebuild

/** Why an image did not reach the registry. `step` says what was being asked of it. */
enum PushFailure:
  case Refused(step: String, status: Int)

  /** No answer in time, or no connection. `error` is the class of the exception. */
  case Unreachable(step: String, error: String)

  /** The registry accepted an upload and did not say where to send it. */
  case NoUploadLocation

  /** The registry asked who is pushing, and no credentials were given. */
  case CredentialsNeeded(step: String)

  /** The registry's token service took the credentials and answered without a token. */
  case NoToken

  def message: String = this match
    case Refused(step, status) => s"the registry answered $status to $step"
    case NoUploadLocation => "the registry started a blob upload without a Location"
    case CredentialsNeeded(step) =>
      s"the registry asks who is pushing at $step: set ${Options.RegistryUser} and ${Options.RegistryPassword}"
    case NoToken => "the registry's token service answered without a token"
    case Unreachable(step, error) => s"the registry did not answer $step: $error"
