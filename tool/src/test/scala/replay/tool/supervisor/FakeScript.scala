package replay.tool.supervisor

/** What a [[FakeEngine]] does. Unless its line says otherwise it sends `Ready`, replays every hour at once,
  * acknowledges `CancelHour` and halts on `Shutdown`.
  */
enum FakeScript:
  case Happy
  case WithoutCoverage

  /** Every hour fails as `no export`. */
  case FailsHours

  /** Hours stay in flight after one `Progress`. */
  case HoldsHours

  /** Hours stay in flight after one `Progress` that says their runs are not counted yet. */
  case NotCountedYet

  /** Holds its first hour. Once that is cancelled, it sends frames for the cancelled attempt before and after the
    * acknowledgement, in between the frames of the hours it then replays.
    */
  case LateFrames

  /** Holds hours and never answers `CancelHour`. */
  case IgnoresCancel

  /** Sends `Ready` with protocol version 0. */
  case ProtocolZero

  /** Its first frame is a `Progress`. */
  case ProgressFirst

  /** Its first bytes are not a frame. */
  case GarbageFirst

  /** After an hour's first `Progress`, sends bytes that are not a frame. */
  case Garbage

  /** After an hour's first `Progress`, announces a frame over the limit. */
  case Oversize

  /** After an hour's first `Progress` it sends nothing more. It reads nothing either, not even `Shutdown`, and does not
    * exit when the socket closes.
    */
  case GoesSilent

  /** Holds its first hour after one `Progress`. Its second hour moves for `FakeEngine.secondHourMoves`, and then both
    * are replayed.
    */
  case MovesSecondHour

  /** Halts after an hour's first `Progress`. */
  case Dies

  /** Holds its first hour and halts after the first `Progress` of its second. */
  case DiesWithTwoHours

  /** Halts without connecting. */
  case DiesBeforeReady

  /** Connects and sends nothing, whatever happens to the socket. */
  case NeverReady

  /** Sends `StartFailed` in place of `Ready`. */
  case StartFails

  /** Prints far more than a pipe holds to stdout and stderr, before `Ready` and in every hour. */
  case FloodsOutput
