package replay.tool.supervisor

import cats.effect.IO

/** An attempt the replay JVM was asked to replay.
  *
  * @param progress
  *   the latest while the attempt is in flight; none before its first `Progress` and once it has ended
  * @param counted
  *   waits until the replay JVM has counted the hour's runs. It does not return for an attempt that ends before that
  * @param outcome
  *   waits for the end of the attempt. It always comes: a JVM that dies, hangs or cannot be read ends its attempts
  */
final case class HourAttempt(progress: IO[Option[AttemptProgress]], counted: IO[Unit], outcome: IO[HourOutcome])
