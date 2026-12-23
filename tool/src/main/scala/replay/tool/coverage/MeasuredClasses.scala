package replay.tool.coverage

import org.jacoco.core.runtime.WildcardMatcher
import replay.domain.CoverageScope
import replay.tool.report.ReportWarning

/** The classes coverage is measured for: those of the adapter's scope, without the adapter itself and without test
  * classes, whatever the scope says. The agent that records and the analysis that reads both take them from here, so
  * what is analysed is what was recorded.
  */
final class MeasuredClasses private (scope: CoverageScope):

  private val included = matcher(scope.includes)
  private val excluded = matcher(scope.excludes)

  /** What follows `-javaagent:<agent jar>=` on the replay JVM's command line. The agent writes nowhere: the engine
    * reads the execution data from it.
    */
  def agentOption: String =
    s"includes=${scope.includes.mkString(":")},excludes=${scope.excludes.mkString(":")},output=none"

  /** @param vmName
    *   a class as its class file names it, such as `com/example/allocation/Allocator$Line`
    */
  private[coverage] def holds(vmName: String): Boolean = included.matches(vmName) && !excluded.matches(vmName)

  // The agent matches names as class files write them, so the analysis does too.
  private def matcher(patterns: List[String]) = WildcardMatcher(patterns.mkString(":").replace('.', '/'))

object MeasuredClasses:

  private val testClasses = List("*Spec", "*Spec$*", "*Test", "*Test$*")

  /** @param adapterClass
    *   the handler's adapter, as the image manifest names it
    * @return
    *   the warning of the report when the agent would misread the scope
    */
  def of(scope: CoverageScope, adapterClass: String): Either[ReportWarning, MeasuredClasses] =
    val measured = scope.copy(excludes = scope.excludes ++ testClasses ++ List(adapterClass, s"$adapterClass$$*"))
    Either.cond(measured.isUsable, MeasuredClasses(measured), ReportWarning.CoverageScopeUnusable)
