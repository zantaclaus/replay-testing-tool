package replay.tool.replays

import replay.tool.api.ErrorWord

/** Why an image reference did not lead to an image. A registry that fails is kept apart from an image that is not
  * there, so the first can be tried again and the second cannot.
  */
enum ImageProblem(val error: ErrorWord):
  case InvalidReference extends ImageProblem(ErrorWord.InvalidImageReference)
  case AmbiguousCommit extends ImageProblem(ErrorWord.AmbiguousCommit)
  case UnknownImage extends ImageProblem(ErrorWord.UnknownImage)
  case RegistryFailed extends ImageProblem(ErrorWord.RegistryFailed)
