package replay.domain

import io.circe.{Codec, Decoder, Encoder}

/** Where a difference is. A path is generalised when it is made: every segment that is not a name (a list index, an id,
  * data used as a map key) is `*`. So the same difference in many runs is one path. What `Name` cannot tell from a name
  * stays in the path: a map key that starts with a letter and has no part that looks like an id.
  */
sealed trait Path:
  def text: String

  /** Whether the engine makes this path today. False only for a path read from where an earlier version stored it,
    * whose call has a name that looks like an id today.
    */
  def isMadeToday: Boolean

object Path:

  /** In the output: `state:/<segments>`. */
  final case class State private[Path] (segments: List[String]) extends Path:
    def text: String = s"state:/${segments.mkString("/")}"
    def isMadeToday: Boolean = true

  /** In the request of a call: `call:<service>.<operation>:request/<segments>`. */
  final case class Request private[Path] (call: CallName, segments: List[String]) extends Path:
    def text: String = s"call:${call.text}:request/${segments.mkString("/")}"
    def isMadeToday: Boolean = call.isName

  /** A whole call: `call:<service>.<operation>`. */
  final case class Call private[Path] (call: CallName) extends Path:
    def text: String = s"call:${call.text}"
    def isMadeToday: Boolean = call.isName

  val AnySegment = "*"

  def state(segments: Seq[String]): Path = State(generalise(segments))

  def request(call: CallName, segments: Seq[String]): Path = Request(call, generalise(segments))

  def call(call: CallName): Path = Call(call)

  private def generalise(segments: Seq[String]): List[String] =
    segments.map(segment => if Name.isName(segment) then segment else AnySegment).toList

  private val stateText = "state:/(.*)".r
  private val callText = "call:([^.:]+)\\.([^.:]+)(?::request/(.*))?".r

  /** Reads a path from its text, which an earlier version may have stored, and generalises it as that path is made
    * today: a segment that counted as a name when it was stored and counts as an id now is read as `*`. A call keeps
    * the name it was stored under, for there is nothing else to call it; `isMadeToday` tells such a path. So a stored
    * row reads whatever has changed since about what a name is. None when the text never was a path.
    */
  def read(text: String): Option[Path] = text match
    case stateText(segments) => Some(state(split(segments)))
    case callText(service, operation, segments) =>
      CallName
        .stored(service, operation)
        .map: call =>
          Option(segments).fold(Path.call(call))(inRequest => request(call, split(inRequest)))
    case _ => None

  private def split(segments: String): List[String] = if segments.isEmpty then Nil else segments.split("/", -1).toList

  given Ordering[Path] = Ordering.by(_.text)

  given Codec[Path] = Codec.from(
    Decoder.decodeString.emap(text => read(text).toRight("not a path")),
    Encoder.encodeString.contramap(_.text)
  )
