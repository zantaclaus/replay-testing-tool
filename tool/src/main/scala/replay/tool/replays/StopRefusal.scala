package replay.tool.replays

import replay.tool.api.ErrorWord

/** Why a replay was not stopped. */
enum StopRefusal(val error: ErrorWord):
  case UnknownReplay extends StopRefusal(ErrorWord.UnknownReplay)

  /** Every hour of the replay had already ended, so there was nothing left to stop. */
  case ReplayEnded extends StopRefusal(ErrorWord.ReplayEnded)
