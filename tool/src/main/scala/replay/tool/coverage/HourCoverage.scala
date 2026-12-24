package replay.tool.coverage

import replay.tool.report.ReportWarning

/** Whether an hour ended with execution data.
  *
  * @param finishedWithData
  *   the hour finished and recorded execution data
  * @param failure
  *   why the hour recorded none, when whoever saved the hour knew
  */
private[coverage] final case class HourCoverage(finishedWithData: Boolean, failure: Option[ReportWarning]):

  def recorded: Either[ReportWarning, Unit] =
    Either.cond(finishedWithData, (), failure.getOrElse(ReportWarning.HourWithoutCoverage))
