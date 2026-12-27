package replay.tool.queue

import replay.tool.vocabulary.ReportWarning

/** The coverage data of one replayed hour. */
enum HourCoverage:
  /** JaCoCo execution data: everything the replay JVM has run so far, this hour included. */
  case Recorded(data: Array[Byte])

  /** The replay was started without coverage. */
  case Off

  /** The replay has coverage on and the hour gave no data; the warning is what the report will say about it. */
  case NotRecorded(warning: ReportWarning)
