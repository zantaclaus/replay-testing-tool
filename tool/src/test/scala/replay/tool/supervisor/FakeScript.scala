package replay.tool.supervisor

/** What a [[FakeEngine]] does. Unless its line says otherwise it sends `Ready`, replays every hour at once,
  * acknowledges `CancelHour` and halts on `Shutdown`.
  */
enum FakeScript:
  case Happy

  /** Hours stay in flight, and `CancelHour` is never answered. */
  case IgnoresCancel

  /** It reads nothing after `Ready`, not even `Shutdown`, and does not exit when the socket closes. */
  case GoesSilent

  /** Halts when it is asked for an hour. */
  case Dies

  /** Halts without connecting. */
  case DiesBeforeReady

  /** Sends `StartFailed` in place of `Ready`. */
  case StartFails

  /** Prints far more than a pipe holds to stdout and stderr, before `Ready` and in every hour. */
  case FloodsOutput
