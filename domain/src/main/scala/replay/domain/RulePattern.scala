package replay.domain

import io.circe.{Codec, Decoder, Encoder}

import RulePattern.{Step, Target}

/** The paths a rule applies to. It has the three forms of a [[Path]]; a segment is a name, `*` (one segment) or `**`
  * (any number of segments), and a service or an operation is a name or `*`.
  */
final case class RulePattern private (target: Target, steps: List[Step]):

  def text: String =
    def segments = steps.map(_.text).mkString("/")
    target match
      case Target.State => s"state:/$segments"
      case Target.Call(service, operation) => s"call:${service.text}.${operation.text}"
      case Target.Request(service, operation) => s"call:${service.text}.${operation.text}:request/$segments"

  def matches(path: Path): Boolean = segmentsOf(path).exists(RulePattern.stepsMatch(steps, _, orAbove = false))

  /** Whether the path is at or under a path this pattern matches, which is what an `ignore` rule drops. */
  def covers(path: Path): Boolean = segmentsOf(path).exists(RulePattern.stepsMatch(steps, _, orAbove = true))

  /** The path's segments when it is of this pattern's form and names a call this pattern names. */
  private def segmentsOf(path: Path): Option[List[String]] = (target, path) match
    case (Target.State, Path.State(segments)) => Some(segments)
    case (Target.Call(service, operation), Path.Call(call)) =>
      Option.when(service.matches(call.service) && operation.matches(call.operation))(Nil)
    case (Target.Request(service, operation), Path.Request(call, segments)) =>
      Option.when(service.matches(call.service) && operation.matches(call.operation))(segments)
    case _ => None

object RulePattern:

  private[RulePattern] enum Step:
    case Named(name: String)
    case One
    case Many

    def text: String = this match
      case Named(name) => name
      case One => "*"
      case Many => "**"

    def matches(segment: String): Boolean = this match
      case Named(name) => name == segment
      case One | Many => true

  private[RulePattern] enum Target:
    case State
    case Call(service: Step, operation: Step)
    case Request(service: Step, operation: Step)

  private val stateText = "state:/(.+)".r
  private val callText = "call:([^.:]+)\\.([^.:]+)(?::request/(.+))?".r

  /** None when the text is not a rule pattern. The adapter-api factory accepts exactly the same texts. */
  def parse(text: String): Option[RulePattern] = text match
    case stateText(segments) => steps(segments).map(RulePattern(Target.State, _))
    case callText(service, operation, segments) =>
      for
        service <- nameOrAny(service)
        operation <- nameOrAny(operation)
        pattern <- Option(segments) match
          case None => Some(RulePattern(Target.Call(service, operation), Nil))
          case Some(segments) => steps(segments).map(RulePattern(Target.Request(service, operation), _))
      yield pattern
    case _ => None

  private def steps(segments: String): Option[List[Step]] =
    val parsed = segments
      .split("/", -1)
      .toList
      .map:
        case "**" => Some(Step.Many)
        case segment => nameOrAny(segment)
    Option.when(parsed.forall(_.isDefined))(parsed.flatten)

  private def nameOrAny(text: String): Option[Step] =
    if text == "*" then Some(Step.One) else Option.when(Name.hasShape(text))(Step.Named(text))

  private def stepsMatch(steps: List[Step], segments: List[String], orAbove: Boolean): Boolean =
    (steps, segments) match
      case (Nil, rest) => rest.isEmpty || orAbove
      case (Step.Many :: later, _) =>
        stepsMatch(later, segments, orAbove) || (segments.nonEmpty && stepsMatch(steps, segments.tail, orAbove))
      case (step :: later, segment :: rest) => step.matches(segment) && stepsMatch(later, rest, orAbove)
      case (_, Nil) => false

  given Ordering[RulePattern] = Ordering.by(_.text)

  given Codec[RulePattern] = Codec.from(
    Decoder.decodeString.emap(text => parse(text).toRight("not a rule pattern")),
    Encoder.encodeString.contramap(_.text)
  )
