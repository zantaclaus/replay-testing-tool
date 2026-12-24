package replay.tool.queue

/** When an hour that an attempt gave back to the queue may be claimed again. */
private[queue] enum ClaimAgain:
  case AtOnce

  /** After the retry pause, once for each try at the hour that has failed, so that what failed it has time to pass: a
    * registry that did not answer, a bucket out of reach, an instance that cannot start a replay JVM.
    */
  case AfterAPause
