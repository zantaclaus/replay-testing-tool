package replay.tool.coverage

import replay.tool.report.CoverageFile

/** The lines the replay ran, before anyone looked for the files' source text.
  *
  * @param classes
  *   the measured classes that hold code
  * @param files
  *   by path
  */
private[coverage] final case class AnalysedCode(classes: Int, files: List[CoverageFile])
