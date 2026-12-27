package replay.engine.image

import scala.util.Try

/** The JaCoCo agent's execution data, when the JVM runs under the agent. The agent is found by name at run time, so the
  * engine needs no agent to compile or to start.
  */
private[engine] object CoverageDump:

  /** Everything recorded since the JVM started, without resetting it: the hours of a replay add up. None when there is
    * no agent or it cannot be read.
    */
  def read(): Option[Array[Byte]] =
    Try:
      val agent = Class.forName("org.jacoco.agent.rt.RT").getMethod("getAgent").invoke(null)
      Class
        .forName("org.jacoco.agent.rt.IAgent")
        .getMethod("getExecutionData", classOf[Boolean])
        .invoke(agent, java.lang.Boolean.FALSE)
    .toOption.collect { case data: Array[Byte] => data }
