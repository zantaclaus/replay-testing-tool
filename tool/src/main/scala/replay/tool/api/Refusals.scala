package replay.tool.api

import replay.tool.replays.{ImageProblem, StartRefusal, StopRefusal}

/** The error each refusal of the tool is answered with. */
private[api] object Refusals:

  def error(problem: ImageProblem): ErrorWord = problem match
    case ImageProblem.InvalidReference => ErrorWord.InvalidImageReference
    case ImageProblem.AmbiguousCommit => ErrorWord.AmbiguousCommit
    case ImageProblem.UnknownImage => ErrorWord.UnknownImage
    case ImageProblem.RegistryFailed => ErrorWord.RegistryFailed

  def error(refusal: StartRefusal): ErrorWord = refusal match
    case StartRefusal.FromAfterTo => ErrorWord.FromAfterTo
    case StartRefusal.TooManyHours => ErrorWord.TooManyHours
    case StartRefusal.InvalidLanes => ErrorWord.InvalidLanes
    case StartRefusal.NoImage(problem) => error(problem)
    case StartRefusal.AdapterApiUnsupported => ErrorWord.AdapterApiUnsupported
    case StartRefusal.HandlerNotInImage => ErrorWord.HandlerNotInImage

  def error(refusal: StopRefusal): ErrorWord = refusal match
    case StopRefusal.UnknownReplay => ErrorWord.UnknownReplay
    case StopRefusal.ReplayEnded => ErrorWord.ReplayEnded
