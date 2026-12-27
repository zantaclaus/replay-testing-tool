package replay.tool.images

/** Why an image could not be resolved, listed or pulled. */
enum ImageFailure:

  /** The registry answers, and has no such tag, commit, digest or layer. */
  case UnknownImage

  /** The commit prefix is the start of more than one commit tag. */
  case AmbiguousCommit

  /** The registry holds what was asked for, and it is not what `image-build` makes: an image without the three layers,
    * a first layer without a `manifest.json` that reads.
    */
  case NotAReplayImage

  case RegistryFailed(fault: RegistryFault)

  /** Whether asking again later may give the image: the registry did not answer, had no time for the request or
    * answered with its own failure, or this instance could not unpack what it got. An image that is not there or is not
    * a replay image stays that way.
    */
  def retryable: Boolean = this match
    case UnknownImage | AmbiguousCommit | NotAReplayImage => false
    case RegistryFailed(fault) =>
      fault match
        case RegistryFault.Status(code) => code >= 500 || code == 408 || code == 429
        case RegistryFault.Unreachable(_) | RegistryFault.LayerUnreadable(_) => true
        case RegistryFault.NotStored(_) | RegistryFault.FolderUnreadable => true
        case RegistryFault.Malformed | RegistryFault.DigestMismatch => false
        case RegistryFault.TooLarge | RegistryFault.UnsafeEntry => false
