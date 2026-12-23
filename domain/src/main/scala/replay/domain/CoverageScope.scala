package replay.domain

import io.circe.Codec

/** The code under test, as class-name patterns for the JaCoCo agent. */
final case class CoverageScope(includes: List[String], excludes: List[String]) derives Codec.AsObject:

  /** The agent takes its patterns from one option string. An entry with any other character would end the list or the
    * option, so a scope that has one, or includes nothing, is not given to the agent.
    */
  def isUsable: Boolean = includes.nonEmpty && (includes ++ excludes).forall(CoverageScope.entry.matches)

object CoverageScope:
  private val entry = "[A-Za-z0-9_.$*?]+".r
