package replay.engine

/** What a replay JVM ends with. The heap that ran out ends it with 3, by a flag of the JVM's command line. */
private[engine] object ExitStatus:

  /** The tool asked for it. */
  val Stopped = 0

  /** An exception ended one of the engine's threads. The last frame says which, unless the socket was the trouble. */
  val Failed = 1

  /** More threads were abandoned after timeouts than there are lanes. */
  val LanesExhausted = 4

  /** The tool closed the connection, or sent what is not a frame. */
  val ConnectionEnded = 5
