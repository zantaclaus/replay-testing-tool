package replay.tool.replays

import replay.tool.api.ErrorWord

/** Why a replay was not started.
  *
  * @param field
  *   the field of the request at fault
  */
enum StartRefusal(val error: ErrorWord, val field: String):
  case FromAfterTo extends StartRefusal(ErrorWord.FromAfterTo, "from")
  case TooManyHours extends StartRefusal(ErrorWord.TooManyHours, "to")
  case InvalidLanes extends StartRefusal(ErrorWord.InvalidLanes, "lanes")
  case NoImage(problem: ImageProblem) extends StartRefusal(problem.error, "image")

  /** The image was built against a newer adapter-api than this tool has. */
  case AdapterApiUnsupported extends StartRefusal(ErrorWord.AdapterApiUnsupported, "image")
  case HandlerNotInImage extends StartRefusal(ErrorWord.HandlerNotInImage, "handler")
