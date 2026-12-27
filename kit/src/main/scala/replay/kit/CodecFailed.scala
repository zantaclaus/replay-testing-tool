package replay.kit

/** Why one call of a fake failed on the codec's side. The message is a fixed text: what the codec threw is the cause,
  * and its message may quote the recorded value.
  */
sealed abstract class CodecFailed(what: String, cause: Throwable) extends RuntimeException(what, cause)

/** The codec could not read the recorded response of a call as the type the client method returns. */
final class AnswerNotDecoded private[kit] (cause: Throwable)
    extends CodecFailed("a recorded response does not decode", cause)

/** The codec could not write an argument of a client method as the request of its call. */
final class RequestNotEncoded private[kit] (cause: Throwable) extends CodecFailed("a request does not encode", cause)
