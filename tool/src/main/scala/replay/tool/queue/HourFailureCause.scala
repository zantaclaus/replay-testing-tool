package replay.tool.queue

import doobie.Meta
import io.circe.Codec
import replay.domain.FixedWord
import replay.tool.database.StoredWords
import replay.protocol.{HourFailure, StartFailure}

/** Why an hour, or one attempt at it, failed. The engine's own words and the ones only the tool can know. */
enum HourFailureCause(val word: String):
  case Engine(failure: HourFailure) extends HourFailureCause(failure.word)
  case Start(failure: StartFailure) extends HourFailureCause(failure.word)

  /** The replay JVM of this image speaks another protocol version than the tool. */
  case ProtocolMismatch extends HourFailureCause("protocol mismatch")

  /** The image of the replay could not be had from the registry. */
  case ImageUnavailable extends HourFailureCause("image unavailable")

  /** Every attempt the hour may have ended in a failure that could be retried. */
  case AttemptsExhausted extends HourFailureCause("attempts exhausted")

object HourFailureCause:

  val all: List[HourFailureCause] =
    HourFailure.values.toList.map(Engine(_)) ++ StartFailure.values.toList.map(Start(_)) ++
      List(ProtocolMismatch, ImageUnavailable, AttemptsExhausted)

  given Codec[HourFailureCause] = FixedWord.codec(all.toArray)(_.word)
  given Meta[HourFailureCause] = StoredWords.fixedWord(all)(_.word)
