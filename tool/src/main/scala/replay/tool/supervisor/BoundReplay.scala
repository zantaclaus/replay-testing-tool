package replay.tool.supervisor

import replay.domain.CoverageScope

import java.nio.file.Path

/** The replay a replay JVM is bound to, as far as the JVM must know it.
  *
  * @param image
  *   the folder the image was unpacked to
  * @param coverage
  *   what the JaCoCo agent measures, from [[CoverageAgent.scope]] and usable; none runs the JVM without the agent
  */
final case class BoundReplay(image: Path, handler: String, lanes: Int, coverage: Option[CoverageScope])
