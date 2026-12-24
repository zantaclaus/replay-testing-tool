package replay.domain

import io.circe.{Codec, Decoder, Encoder}

/** Where a difference is. A path is generalised when it is made: every segment that is not a name (a list index, an id,
  * data used as a map key) is `*`. So the same difference in many runs is one path. What `Name` cannot tell from a
  * name, a map key that is a plain word, stays in the path.
  */
sealed trait Path:
  def text: String

object Path:

  /** In the output: `state:/<segments>`. */
  final case class State private[Path] (segments: List[String]) extends Path:
    def text: String = s"state:/${segments.mkString("/")}"

  /** In the request of a call: `call:<service>.<operation>:request/<segments>`. */
  final case class Request private[Path] (call: CallName, segments: List[String]) extends Path:
    def text: String = s"call:${call.text}:request/${segments.mkString("/")}"

  /** A whole call: `call:<service>.<operation>`. */
  final case class Call private[Path] (call: CallName) extends Path:
    def text: String = s"call:${call.text}"

  val AnySegment = "*"

  def state(segments: Seq[String]): Path = State(generalise(segments))

  def request(call: CallName, segments: Seq[String]): Path = Request(call, generalise(segments))

  def call(call: CallName): Path = Call(call)

  private def generalise(segments: Seq[String]): List[String] =
    segments.map(segment => if Name.isName(segment) then segment else AnySegment).toList

  private val stateText = "state:/(.*)".r
  private val callText = "call:([^.:]+)\\.([^.:]+)(?::request/(.*))?".r

  /** Reads a path back from its text. None when the text is not a generalised path. */
  def parse(text: String): Option[Path] = text match
    case stateText(segments) => generalised(segments).map(State(_))
    case callText(service, operation, segments) =>
      for
        call <- CallName.parse(service, operation)
        path <- Option(segments).fold(Option[Path](Call(call)))(generalised(_).map(Request(call, _)))
      yield path
    case _ => None

  private def generalised(segments: String): Option[List[String]] =
    val parts = if segments.isEmpty then Nil else segments.split("/", -1).toList
    Option.when(parts.forall(part => part == AnySegment || Name.isName(part)))(parts)

  given Ordering[Path] = Ordering.by(_.text)

  given Codec[Path] = Codec.from(
    Decoder.decodeString.emap(text => parse(text).toRight("not a path")),
    Encoder.encodeString.contramap(_.text)
  )
