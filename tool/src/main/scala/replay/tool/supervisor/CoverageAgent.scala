package replay.tool.supervisor

import replay.domain.CoverageScope

import java.nio.file.Path

object CoverageAgent:

  private val testClasses = List("*Spec", "*Spec$*", "*Test", "*Test$*")

  /** What is measured for one handler: the scope its adapter describes, without test classes and without the adapter
    * with everything nested in it. The analysis of the data must use this same scope. Whether it is usable is for the
    * caller to check: the adapter class comes from an image.
    */
  def scope(described: CoverageScope, adapterClass: String): CoverageScope =
    described.copy(excludes = described.excludes ++ testClasses ++ List(adapterClass, s"$adapterClass$$*"))

  /** `output=none`: the engine reads the data from the agent in memory, and nothing is written to disk. */
  private[supervisor] def option(jar: Path, scope: CoverageScope): String =
    s"-javaagent:$jar=includes=${scope.includes.mkString(":")},excludes=${scope.excludes.mkString(":")},output=none"
