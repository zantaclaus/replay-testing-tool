package replay.tool.queue

/** The coverage data of one replayed hour. */
enum HourCoverage:
  /** JaCoCo execution data: everything the replay JVM has run so far, this hour included. */
  case Recorded(data: Array[Byte])

  /** The replay was started without coverage. */
  case Off

  case NotRecorded(failure: CoverageFailure)
