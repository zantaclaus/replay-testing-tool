package replay.tool.supervisor

import cats.effect.IO

/** An attempt the replay JVM was asked to replay.
  *
  * @param progress
  *   the latest while the attempt is in flight; none before its first `Progress` and once it has ended
  * @param outcome
  *   waits for the end of the attempt. It always comes: a JVM that dies, hangs or cannot be read ends its attempts
  */
final case class HourAttempt(progress: IO[Option[AttemptProgress]], outcome: IO[HourOutcome])
