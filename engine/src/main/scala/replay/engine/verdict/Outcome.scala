package replay.engine.verdict

/** What became of handing a run to the adapter. */
private[engine] enum Outcome:
  case AdapterNotMade
  case InputThrew
  case TimedOut

  /** `replay` threw. Only the class of what was thrown is ever read. */
  case Threw(thrown: Throwable)

  /** `replay` returned; `None` when it returned null. */
  case Returned(output: Option[String])
