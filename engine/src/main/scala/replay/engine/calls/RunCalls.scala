package replay.engine.calls

import io.circe.Json
import io.circe.parser.parse
import replay.adapter.RecordedCalls
import replay.domain.{CallName, Difference, DifferenceKind, Path}
import replay.engine.compare.{Comparison, Rules}

/** The recorded calls of one run, answering the calls the new code makes. Thread-safe: the handler may ask from any
  * thread, and the watchdog closes it from its own.
  */
private[engine] final class RunCalls(recorded: Vector[RecordedCall], rules: Rules) extends RecordedCalls:

  private var unanswered = recorded
  private var requestDifferences = List.empty[Difference]
  private var failure = Option.empty[CallFailure]
  private var closed = false

  def answer(service: String, operation: String, request: String): String = synchronized:
    if closed then throw new IllegalStateException("the run has ended")
    if failure.isDefined then throw new RunCalls.Refused
    // A null is no name either. It is refused like any other, for the mark has to be set before anything is thrown.
    Option(service).zip(Option(operation)).flatMap(CallName.parse(_, _)) match
      case None => refuse(CallFailure.MalformedName)
      case Some(call) =>
        // A request that is not JSON is compared as the text it is, so it shows as a `type` difference.
        val asked = parse(request).getOrElse(Json.fromString(request))
        best(call, asked) match
          case None => refuse(CallFailure.Unrecorded(call))
          case Some((chosen, differences)) =>
            unanswered = unanswered.filterNot(_ eq chosen)
            requestDifferences = differences ++ requestDifferences
            chosen.response.noSpaces

  /** Ends the run: every later call is refused. */
  def close(): CallsOutcome = synchronized:
    closed = true
    val neverAsked = unanswered.map(call => Difference(Path.call(call.name), DifferenceKind.Missing))
    CallsOutcome(failure, requestDifferences ++ neverAsked)

  /** The recorded call that answers, with the differences of its request: the first equal one, or else the nearest.
    * Only the calls asked so far are known, so the nearest may be the equal of a request that is asked later.
    */
  private def best(call: CallName, asked: Json): Option[(RecordedCall, List[Difference])] =
    // Lazy and remembered: the search stops at an equal request, and no candidate is compared twice.
    val candidates = unanswered
      .to(LazyList)
      .filter(_.name == call)
      .map: candidate =>
        val differences = Comparison.request(call, candidate.request, asked)
        (candidate, differences, rules.leftForMatching(differences).size)
    candidates
      .find((_, _, left) => left == 0)
      .orElse(candidates.minByOption((_, _, left) => left))
      .map((candidate, differences, _) => (candidate, differences))

  // The mark is set before the throw and stays, so a handler that catches cannot go on to a Match.
  private def refuse(why: CallFailure): Nothing =
    failure = Some(why)
    throw new RunCalls.Refused

private object RunCalls:

  /** Carries nothing: the verdict was recorded before it was thrown. */
  private final class Refused extends RuntimeException("no recorded answer", null, false, false)
