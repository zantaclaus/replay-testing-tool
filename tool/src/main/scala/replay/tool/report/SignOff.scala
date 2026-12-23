package replay.tool.report

import io.circe.syntax.*
import io.circe.{Codec, Encoder}
import replay.domain.Hour
import replay.tool.queue.HourStatus
import replay.tool.replays.Totals
import replay.tool.settings.SignOffSettings

/** The report's judgement of whether the replay is good enough to trust the new code: ready only when every check
  * passed.
  */
final case class SignOff(checks: List[SignOffCheck]):
  def ready: Boolean = checks.forall(_.passed)

object SignOff:

  /** Holds a replay against the thresholds. A full day is a date of which all 24 hours finished. */
  def of(hours: List[ReportHour], totals: Totals, coverage: Coverage, thresholds: SignOffSettings): SignOff =
    val finished = hours.collect { case hour if hour.status == HourStatus.Finished => hour.hour }
    val longestGap = coverage match
      case measured: Coverage.Measured =>
        Some(measured.files.flatMap(_.gaps).map(gap => gap.lines.last - gap.lines.first + 1).maxOption.getOrElse(0))
      case Coverage.Off | Coverage.NotMeasured => None
    SignOff(
      List(
        SignOffCheck.EveryHourFinished(finished.size, hours.size),
        SignOffCheck.ErrorShare(totals.counts.errorShare, thresholds.maxErrorShare),
        SignOffCheck.FullDays(Hour.fullDays(finished).size, thresholds.minFullDays),
        SignOffCheck.CoverageMeasured(longestGap.isDefined),
        SignOffCheck.CoverageGaps(longestGap, thresholds.maxGapLines)
      )
    )

  private val fields: Codec.AsObject[SignOff] = Codec.AsObject.derived

  given Codec.AsObject[SignOff] = Codec.AsObject.from(
    fields,
    Encoder.AsObject.instance(signOff => fields.encodeObject(signOff).add("ready", signOff.ready.asJson))
  )
