package replay.tool.coverage

import replay.tool.report.Coverage

object LongestGap:

  /** In lines, as the sign-off holds it against its threshold: 0 when every line ran, none when coverage was not
    * measured.
    */
  def of(coverage: Coverage): Option[Int] = coverage match
    case Coverage.Measured(_, _, files, _) =>
      Some(files.flatMap(_.gaps).map(gap => gap.lines.last - gap.lines.first + 1).maxOption.getOrElse(0))
    case Coverage.Off | Coverage.NotMeasured => None
