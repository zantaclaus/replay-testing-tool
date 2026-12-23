package replay.tool.images

/** Why an image could not be resolved, listed or pulled. */
enum ImageFailure:

  /** The registry answers, and has no such tag, commit, digest or layer. */
  case UnknownImage

  /** The commit prefix is the start of more than one commit tag. */
  case AmbiguousCommit

  case RegistryFailed(fault: RegistryFault)
