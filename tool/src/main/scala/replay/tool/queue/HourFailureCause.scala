package replay.tool.queue

import doobie.Meta
import io.circe.{Codec, Decoder, Encoder}
import replay.protocol.{HourFailure, StartFailure}
import replay.tool.supervisor.JvmLoss

/** Why an hour, or one attempt at it, failed. The engine's own words and the ones only the tool can know. */
enum HourFailureCause(val word: String):
  case Engine(failure: HourFailure) extends HourFailureCause(failure.word)
  case Start(failure: StartFailure) extends HourFailureCause(failure.word)

  /** How the replay JVM of an attempt was lost. An hour itself fails as [[JvmNotStarted]] or [[AttemptsExhausted]]. */
  case Jvm(loss: JvmLoss) extends HourFailureCause(loss.word)

  /** The replay JVM of this image speaks another protocol version than the tool. */
  case ProtocolMismatch extends HourFailureCause("protocol mismatch")

  /** The image of the replay could not be had from the registry. */
  case ImageUnavailable extends HourFailureCause("image unavailable")

  /** No replay JVM came up to replay the hour in. */
  case JvmNotStarted extends HourFailureCause("replay JVM not started")

  /** Every attempt the hour may have ended in a failure that could be retried. */
  case AttemptsExhausted extends HourFailureCause("attempts exhausted")

object HourFailureCause:

  /** Every cause but the losses of a replay JVM, whose words [[JvmLoss]] reads: an exit has its code in the word. */
  private[queue] val named: List[HourFailureCause] =
    HourFailure.values.toList.map(Engine(_)) ++ StartFailure.values.toList.map(Start(_)) ++
      List(ProtocolMismatch, ImageUnavailable, JvmNotStarted, AttemptsExhausted)

  private def parse(word: String): Either[String, HourFailureCause] =
    named.find(_.word == word).orElse(JvmLoss.parse(word).map(Jvm(_))).toRight("not one of the fixed words")

  given Codec[HourFailureCause] =
    Codec.from(Decoder.decodeString.emap(parse), Encoder.encodeString.contramap(_.word))
  given Meta[HourFailureCause] = Meta[String].tiemap(parse)(_.word)
