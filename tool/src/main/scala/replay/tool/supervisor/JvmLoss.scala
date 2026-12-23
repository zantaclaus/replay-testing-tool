package replay.tool.supervisor

/** How a replay JVM was lost. Every attempt it held may be tried again. */
enum JvmLoss(val word: String):
  case Exited extends JvmLoss("exited")
  case SocketClosed extends JvmLoss("socket closed")

  /** Bytes that are not a frame, or a frame over the limit. */
  case UnreadableFrame extends JvmLoss("unreadable frame")

  /** An attempt's progress stood still for its run time limit and the read deadline. */
  case Stalled extends JvmLoss("stalled")
  case WriteFailed extends JvmLoss("write failed")

  /** No `Ready` within the ready deadline. */
  case NotReady extends JvmLoss("not ready")

  /** No `HourCancelled` within the stop deadline. */
  case CancelNotAcknowledged extends JvmLoss("cancel not acknowledged")

  /** The tool stopped the JVM while it held the attempt. */
  case Stopped extends JvmLoss("stopped")
