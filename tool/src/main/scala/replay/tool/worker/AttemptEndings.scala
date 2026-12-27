package replay.tool.worker

import cats.effect.IO
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.protocol.AttemptId
import replay.tool.queue.*
import replay.tool.supervisor.HourOutcome
import replay.tool.supervisor.HourOutcome.*

/** Ends attempts in the queue the way they ended here, and logs how. An ending that cannot be written is only logged:
  * the hour's lease ends it.
  */
private[worker] final class AttemptEndings(queue: HourQueue):

  private val logger = Slf4jLogger.getLogger[IO]

  /** @param steps
    *   what the attempt took before the replay JVM was asked for it
    */
  def ended(attempt: AttemptId, steps: AttemptSteps, binding: Binding, outcome: HourOutcome): IO[Unit] =
    val written = outcome match
      case done: Done =>
        val result =
          HourResult(done.counts, done.groups, done.nonMatchRuns, done.ruleHits, binding.coverage(done.coverage))
        fenced(attempt)(queue.save(attempt, result, steps.copy(engine = Some(done.timings))))
          .flatMap(saved => logger.info(s"${named(attempt)}: saved, ${done.counts.runs} runs").whenA(saved))
      case Failed(failure, exception) =>
        logger.warn(s"${named(attempt)}: ${(failure.word :: exception.toList).mkString(": ")}") *>
          fenced(attempt)(queue.fail(attempt, failure, steps)).void
      // Whoever cancelled the attempt ends it: a Stop and the reaper have, the shutdown does, as released.
      case Cancelled => IO.unit
      case JvmLost(cause) =>
        logger.warn(s"${named(attempt)}: replay JVM lost: ${cause.word}") *>
          fenced(attempt)(queue.jvmLost(attempt, cause, steps)).void
      case NotStarted(cause) =>
        logger.warn(s"${named(attempt)}: no replay JVM: ${cause.word}") *>
          fenced(attempt)(queue.notReplayed(attempt, HourFailureCause.Jvm(cause), steps)).void
      case StartFailed(failure, _) =>
        logger.warn(s"replay ${attempt.replay}: replay JVM cannot start: ${failure.word}") *>
          queue.startFailed(attempt.replay, failure)
      case mismatch: ProtocolMismatch =>
        logger.error(s"replay ${attempt.replay}: ${mismatch.message}") *>
          fenced(attempt)(queue.protocolMismatch(attempt, steps)).void
    tolerating(attempt)(written)

  /** The hour did not get as far as the replay JVM. */
  def notStarted(attempt: AttemptId, why: HourFailureCause): IO[Unit] =
    tolerating(attempt)(fenced(attempt)(queue.notReplayed(attempt, why, AttemptSteps.none)).void)

  def released(attempt: AttemptId, steps: AttemptSteps): IO[Unit] =
    tolerating(attempt)(fenced(attempt)(queue.release(attempt, steps)).void)

  /** @return whether the ending was written */
  private def fenced(attempt: AttemptId)(write: IO[WriteResult]): IO[Boolean] =
    write.flatMap:
      case WriteResult.Written => IO.pure(true)
      case WriteResult.NoLongerHeld =>
        logger.warn(s"${named(attempt)}: lease lost or replay stopped, nothing written").as(false)

  /** An error's message may quote a row, so only its class is logged. Of a save the database refused the SQL state is
    * known, and that says nothing of a run.
    */
  private def tolerating(attempt: AttemptId)(write: IO[Unit]): IO[Unit] =
    write.handleErrorWith:
      case refused: HourNotSaved => logger.warn(s"${named(attempt)}: ${refused.getMessage}")
      case error => logger.warn(s"${named(attempt)}: not ended: ${error.getClass.getName}")

  private def named(attempt: AttemptId): String = s"replay ${attempt.replay} hour ${attempt.hour.text}"
