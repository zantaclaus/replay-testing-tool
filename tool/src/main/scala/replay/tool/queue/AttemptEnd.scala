package replay.tool.queue

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.protocol.AttemptId
import replay.tool.database.StoredWords.given
import replay.tool.settings.QueueSettings

import java.util.UUID

/** The statements that end an attempt: what becomes of the hour, and the attempt's own row. */
private[queue] object AttemptEnd:

  /** The new values of an hour that an attempt gives back: queued again, or failed when its attempts are used up or it
    * has been claimed as often as any hour may be.
    */
  def backToQueue(cause: AttemptCause, settings: QueueSettings): Fragment =
    val counted = if cause.countsAsFailed then 1 else 0
    val exhausted =
      fr"(failed_attempts + $counted >= ${settings.hourAttempts} OR attempt >= ${QueueSettings.MaxClaims})"
    fr"status = CASE WHEN" ++ exhausted ++ fr"THEN 'failed' ELSE 'queued' END," ++
      fr"failure = CASE WHEN" ++ exhausted ++ fr"THEN ${HourFailureCause.AttemptsExhausted.word} END," ++
      fr"finished_at = CASE WHEN" ++ exhausted ++ fr"THEN now() END," ++
      fr"""failed_attempts = failed_attempts + $counted,
           solo = solo OR ${cause == AttemptCause.JvmLost},
           holder = NULL,
           heartbeat_at = NULL"""

  /** The new values of an hour that will not be tried again. */
  def failed(failure: HourFailureCause): Fragment =
    fr"""status = 'failed',
         failure = ${failure.word},
         finished_at = now(),
         failed_attempts = failed_attempts + 1,
         holder = NULL,
         heartbeat_at = NULL"""

  /** The fence: changes the hour only while this attempt still holds it. */
  def changeHour(attempt: AttemptId, holder: UUID, newValues: Fragment): Update0 =
    (fr"UPDATE replay_hour SET" ++ newValues ++
      fr"""WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour}
             AND holder = $holder AND attempt = ${attempt.number} AND status = 'running'""").update

  /** The attempt's own row. An attempt that has already ended keeps how it ended. */
  def close(
      attempt: AttemptId,
      cause: AttemptCause,
      failure: Option[HourFailureCause],
      steps: AttemptSteps
  ): Fragment =
    // The transaction that saves an hour ends with this statement, so the time since it began is the save.
    val saveMillis =
      if cause == AttemptCause.Saved then fr"(extract(epoch FROM clock_timestamp() - now()) * 1000)::bigint"
      else fr"NULL"
    fr"""UPDATE hour_attempt
         SET ended_at = now(),
             cause = ${cause.word},
             failure = ${failure.map(_.word)},
             image_millis = ${steps.image.map(_.toMillis)},
             jvm_start_millis = ${steps.jvmStart.map(_.toMillis)},
             wait_millis = ${steps.engine.map(_.waiting.toMillis)},
             replay_millis = ${steps.engine.map(_.replaying.toMillis)},
             save_millis = """ ++ saveMillis ++
      fr"""WHERE replay_id = ${attempt.replay} AND hour = ${attempt.hour} AND number = ${attempt.number}
             AND ended_at IS NULL"""

  /** Ends the attempt as `stopped` when its hour was stopped under it. */
  def closeStopped(attempt: AttemptId, steps: AttemptSteps): Update0 =
    (close(attempt, AttemptCause.Stopped, None, steps) ++
      fr"""AND EXISTS (
             SELECT 1 FROM replay_hour h
             WHERE h.replay_id = hour_attempt.replay_id AND h.hour = hour_attempt.hour
               AND h.attempt = hour_attempt.number AND h.status = 'stopped')""").update

  /** Fails every hour of the replay that has not ended, whoever holds it, and ends the attempts in flight.
    *
    * Two statements, because an hour may be claimed while the first waits for its row: the first then fails that hour
    * too, but could not see the attempt the claim wrote. The second statement can.
    */
  def failReplay(replay: UUID, failure: HourFailureCause): ConnectionIO[Unit] =
    val failHours =
      sql"""UPDATE replay_hour
            SET status = 'failed',
                failure = ${failure.word},
                finished_at = now(),
                failed_attempts = failed_attempts + CASE WHEN status = 'running' THEN 1 ELSE 0 END,
                holder = NULL,
                heartbeat_at = NULL
            WHERE replay_id = $replay AND status IN ('queued', 'running')"""
    val endAttempts =
      sql"""UPDATE hour_attempt a
            SET ended_at = now(), cause = ${AttemptCause.HourFailed.word}, failure = ${failure.word}
            FROM replay_hour h
            WHERE a.replay_id = $replay AND a.ended_at IS NULL
              AND h.replay_id = a.replay_id AND h.hour = a.hour AND h.attempt = a.number AND h.status = 'failed'"""
    failHours.update.run *> endAttempts.update.run.void
