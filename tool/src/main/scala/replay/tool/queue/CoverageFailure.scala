package replay.tool.queue

/** Why an hour of a replay with coverage on recorded no coverage data. */
enum CoverageFailure(val word: String):
  /** The replay JVM runs without the agent. */
  case NoAgent extends CoverageFailure("no agent")

  /** The replay JVM could not read the agent's data at the end of the hour. */
  case AgentUnreadable extends CoverageFailure("agent unreadable")
