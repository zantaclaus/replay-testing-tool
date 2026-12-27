package replay.tool.supervisor

/** How a replay JVM was lost. Every attempt it held may be tried again. */
enum JvmLoss:
  /** The process ended by itself or was killed from outside. The code tells apart an engine that an exception ended (1,
    * and the log says which), a heap that ran out (3), lanes that ran out (4), a connection the engine saw end (5) and
    * a container that was over its memory (137).
    */
  case Exited(code: Int)

  /** The connection ended and the process did not. */
  case SocketClosed

  /** Bytes that are not a frame, or a frame over the limit. */
  case UnreadableFrame

  /** No attempt in flight moved for two run time limits and the read deadline. */
  case Stalled

  /** The connection took no more. */
  case WriteFailed

  /** No `Ready` within the ready deadline. */
  case NotReady

  /** No `HourCancelled` within the stop deadline. */
  case CancelNotAcknowledged

  /** The tool stopped the JVM while it held the attempt. */
  case Stopped

  def word: String = this match
    case Exited(code) => s"exited $code"
    case SocketClosed => "socket closed"
    case UnreadableFrame => "unreadable frame"
    case Stalled => "stalled"
    case WriteFailed => "write failed"
    case NotReady => "not ready"
    case CancelNotAcknowledged => "cancel not acknowledged"
    case Stopped => "stopped"

object JvmLoss:

  private val withoutCode =
    List(SocketClosed, UnreadableFrame, Stalled, WriteFailed, NotReady, CancelNotAcknowledged, Stopped)

  private val exited = "exited ([0-9]{1,9})".r

  def parse(word: String): Option[JvmLoss] = word match
    case exited(code) => Some(Exited(code.toInt))
    case other => withoutCode.find(_.word == other)
