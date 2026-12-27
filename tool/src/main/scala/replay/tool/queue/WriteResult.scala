package replay.tool.queue

/** What became of an ending an instance wrote for an attempt. */
enum WriteResult:
  case Written

  /** The attempt no longer held its hour: its lease ran out or the replay was stopped, and whoever took the hour has
    * ended the attempt. Nothing was written.
    */
  case NoLongerHeld
