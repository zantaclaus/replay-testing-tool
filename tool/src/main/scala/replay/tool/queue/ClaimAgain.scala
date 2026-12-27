package replay.tool.queue

/** How an hour that an attempt gave back to the queue may be claimed again. */
private[queue] enum ClaimAgain:
  case AtOnce

  /** After the retry pause, once for each try at the hour that has failed. */
  case AfterAPause

  /** After the same pause, and from then on alone in its replay JVM: the hour may be what the last one was lost to, and
    * must not use up the attempts of the hours beside it.
    */
  case Alone
