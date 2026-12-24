package replay.tool.supervisor

import java.nio.file.Path

/** The replay a replay JVM is bound to, as far as the JVM must know it.
  *
  * @param image
  *   the folder the image was unpacked to
  * @param agentOption
  *   what the JaCoCo agent is given, as `replay.tool.coverage.MeasuredClasses` writes it; none runs the JVM without the
  *   agent
  */
final case class BoundReplay(image: Path, handler: String, lanes: Int, agentOption: Option[String])
