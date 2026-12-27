package replay.tool.speedtest

/** Why no speed test was started. */
enum SpeedTestRefusal:

  /** This instance is running one, and runs one at a time. */
  case AlreadyRunning
