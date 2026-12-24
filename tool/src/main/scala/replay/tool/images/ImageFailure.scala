package replay.tool.images

/** Why an image could not be resolved, listed or pulled. */
enum ImageFailure:

  /** The registry answers, and has no such tag, commit, digest or layer. */
  case UnknownImage

  /** The commit prefix is the start of more than one commit tag. */
  case AmbiguousCommit

  case RegistryFailed(fault: RegistryFault)

  /** Whether asking again later may give the image: the registry did not answer or answered with its own failure, or
    * this instance could not unpack what it got. An image that is not there or is not a replay image stays that way.
    */
  def retryable: Boolean = this match
    case RegistryFailed(RegistryFault.Unreachable(_) | RegistryFault.LayerUnreadable(_)) => true
    case RegistryFailed(RegistryFault.Status(code)) => code >= 500
    case _ => false
