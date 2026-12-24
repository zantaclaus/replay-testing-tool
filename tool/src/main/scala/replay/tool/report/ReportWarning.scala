package replay.tool.report

import doobie.Meta
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords

/** Why coverage was on and still not measured. A failure in coverage never fails a replay; it becomes one of these. */
enum ReportWarning(val word: String):
  case CoverageScopeUnusable extends ReportWarning("coverage scope unusable")
  case DescribeFailed extends ReportWarning("describe failed")

  /** The replay JVM did not start under the agent and was started again without it. */
  case CoverageAgentFailed extends ReportWarning("coverage agent failed")
  case HourWithoutCoverage extends ReportWarning("not every hour finished with coverage data")
  case CoverageAnalysisFailed extends ReportWarning("coverage analysis failed")

object ReportWarning:
  given Codec[ReportWarning] = FixedWord.codec(values)(_.word)
  given Meta[ReportWarning] = StoredWords.fixedWord(values)(_.word)
