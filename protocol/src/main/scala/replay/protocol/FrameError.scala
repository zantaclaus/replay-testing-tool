package replay.protocol

/** Why bytes could not be read as frames. It says nothing of what the bytes held. */
enum FrameError:
  /** A frame is longer than [[Protocol.MaxFrameBytes]]. */
  case Oversize

  /** A frame is not the JSON of a frame this side reads. */
  case Malformed
