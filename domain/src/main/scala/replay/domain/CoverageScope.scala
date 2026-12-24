package replay.domain

import io.circe.Codec

/** The code under test, as class-name patterns for the JaCoCo agent. */
final case class CoverageScope(includes: List[String], excludes: List[String]) derives Codec.AsObject:

  /** The agent takes its patterns from one option string. An entry with any other character would end the list or the
    * option, so a scope that has one, or includes nothing, is not given to the agent.
    */
  def isUsable: Boolean = includes.nonEmpty && (includes ++ excludes).forall(CoverageScope.entry.matches)

  /** What is measured for one handler, whatever its scope says: never a test class, and never the adapter or anything
    * nested in it. The agent that records, the analysis that reads and the image build's check all take it from here.
    */
  def measuredFor(adapterClass: String): CoverageScope =
    copy(excludes = excludes ++ CoverageScope.testClasses ++ List(adapterClass, s"$adapterClass$$*"))

object CoverageScope:
  private val entry = "[A-Za-z0-9_.$*?]+".r
  private val testClasses = List("*Spec", "*Spec$*", "*Test", "*Test$*")
