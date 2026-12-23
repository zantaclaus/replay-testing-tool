package replay.engine.verdict

import io.circe.Json
import io.circe.parser.parse
import replay.domain.{Differences, Reason}
import replay.engine.calls.{CallFailure, CallsOutcome}
import replay.engine.compare.{Comparison, Judgement, Rules}

/** The verdict table for a run that was handed to the adapter, in the table's order: the first row that applies
  * decides.
  */
private[engine] object RunVerdict:

  def of(recordedOutput: Json, outcome: Outcome, calls: CallsOutcome, rules: Rules): RunResult =
    outcome match
      case Outcome.InputThrew => RunResult.without(Reason.badInput)
      case Outcome.TimedOut => RunResult.without(Reason.timeout)
      case Outcome.AdapterNotMade => RunResult.without(Reason.adapterNotMade)
      case Outcome.Returned(output) =>
        (calls.failure, output.flatMap(parse(_).toOption)) match
          case (Some(CallFailure.MalformedName), _) => RunResult.without(Reason.malformedCallName)
          case (_, None) => RunResult.without(Reason.outputNotJson)
          case (Some(CallFailure.Unrecorded(call)), _) => RunResult.without(Reason.unrecordedCall(call))
          case (None, Some(replayed)) =>
            judged(rules.judge(Comparison.state(recordedOutput, replayed) ++ calls.differences))
      case Outcome.Threw(thrown) =>
        calls.failure match
          case Some(CallFailure.MalformedName) => RunResult.without(Reason.malformedCallName)
          case Some(CallFailure.Unrecorded(call)) => RunResult.without(Reason.unrecordedCall(call))
          case None => RunResult.without(Reason.newPathError(thrown))

  private def judged(judgement: Judgement): RunResult =
    val reason =
      if judgement.left.isEmpty then None
      else if judgement.unexplained.isEmpty then Some(Reason.approvedRules(judgement.accepting))
      else Some(Reason.difference(Differences.of(judgement.unexplained)))
    RunResult(reason, Differences.of(judgement.left), judgement.applied)
