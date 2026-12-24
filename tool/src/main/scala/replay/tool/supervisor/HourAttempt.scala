package replay.tool.supervisor

import cats.effect.IO

/** An attempt the replay JVM was asked to replay.
  *
  * @param progress
  *   the latest while the attempt is in flight; none before its first `Progress` and once it has ended
  * @param moved
  *   waits until the replay JVM next says something new of an hour whose runs it has counted, for one waiter at a time.
  *   What it said in between is not kept: `progress` has the latest. It does not return for an attempt that ends before
  *   that
  * @param outcome
  *   waits for the end of the attempt. It always comes: a JVM that dies, hangs or cannot be read ends its attempts
  */
final case class HourAttempt(progress: IO[Option[AttemptProgress]], moved: IO[Unit], outcome: IO[HourOutcome])
