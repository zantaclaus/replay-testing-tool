package replay.tool.report

import replay.tool.queue.HourStatus
import replay.tool.vocabulary.{ReplayFailure, ReplayStatus}

/** How a replay ends once its report is built: the status it must still have, and the one it gets. */
private[report] enum ReplayEnd(val from: ReplayStatus, val to: ReplayStatus, val failure: Option[ReplayFailure]):
  case Done extends ReplayEnd(ReplayStatus.Finalizing, ReplayStatus.Done, None)
  case NoHourFinished
      extends ReplayEnd(ReplayStatus.Finalizing, ReplayStatus.Failed, Some(ReplayFailure.NoHourFinished))
  case Stopped extends ReplayEnd(ReplayStatus.Stopped, ReplayStatus.Stopped, None)

private[report] object ReplayEnd:

  def of(claim: FinalizeClaim, hours: List[ReportHour]): ReplayEnd =
    if claim.stopped then Stopped
    else if hours.exists(_.status == HourStatus.Finished) then Done
    else NoHourFinished
