package replay.tool.replays

/** Why a replay was not started.
  *
  * @param field
  *   the field of the request at fault
  */
enum StartRefusal(val field: String):
  case FromAfterTo extends StartRefusal("from")
  case TooManyHours extends StartRefusal("to")
  case InvalidLanes extends StartRefusal("lanes")
  case NoImage(problem: ImageProblem) extends StartRefusal("image")

  /** The image was built against a newer adapter-api than this tool has. */
  case AdapterApiUnsupported extends StartRefusal("image")
  case HandlerNotInImage extends StartRefusal("handler")
