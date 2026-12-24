package replay.tool.replays

/** Why a replay was not stopped. */
enum StopRefusal:
  case UnknownReplay

  /** Every hour of the replay had already ended, so there was nothing left to stop. */
  case ReplayEnded
