package replay.tool.report

import cats.effect.IO
import cats.syntax.all.*
import doobie.Transactor
import doobie.implicits.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.{Description, Digest}
import replay.tool.settings.QueueSettings

import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** Ends replays whose hours have all ended: builds the report and stores it with the replay's last status.
  *
  * Finalize is claimed like an hour, with a lease that is renewed while the report is built, so exactly one instance
  * builds it at a time and any instance takes over from one that died. A build that fails is tried again when its lease
  * has run out, at most [[Finalize.MaxAttempts]] times; then the replay ends `finalize failed`. A build that takes
  * longer than `buildDeadline` counts as one that failed, so a build that hangs does not hold its replay for ever.
  */
final class Finalize private[report] (
    transactor: Transactor[IO],
    instance: UUID,
    queue: QueueSettings,
    build: FinalizeClaim => IO[Report],
    buildDeadline: FiniteDuration = Finalize.BuildDeadline
):

  private val logger = Slf4jLogger.getLogger[IO]

  /** Finalizes one replay if one can be claimed. For every instance's poll.
    *
    * @return
    *   whether there was anything to do
    */
  val finalizeOne: IO[Boolean] =
    for
      givenUp <- FinalizeLease.giveUp(Finalize.MaxAttempts).transact(transactor)
      claimed <- FinalizeLease.claim(instance, queue.lease, Finalize.MaxAttempts).transact(transactor)
      _ <- claimed.traverse_(attempt)
    yield givenUp > 0 || claimed.isDefined

  private def attempt(claim: FinalizeClaim): IO[Unit] =
    // Forgotten at its deadline, not waited for: what hangs may not let itself be cancelled either.
    val stored = build(claim)
      .timeoutAndForget(buildDeadline)
      .flatMap: report =>
        FinalizeLease.store(claim, instance, report, ReplayEnd.of(claim, report.hours)).transact(transactor)
    stored
      .race(leaseLost(claim))
      .flatMap:
        case Left(true) => logger.info(s"replay ${claim.replay} finalized")
        case _ => logger.warn(s"replay ${claim.replay}: finalize lease lost, nothing written")
      .onCancel(FinalizeLease.release(claim, instance).transact(transactor).void)
      // The message of an error may hold what a query or a parser read; only its class is kept.
      .handleErrorWith: error =>
        logger.warn(
          s"replay ${claim.replay}: finalize attempt ${claim.attempt} of ${Finalize.MaxAttempts} failed: " +
            error.getClass.getName
        )

  /** Renews the lease until it is no longer this claim's. A renewal that fails is one heartbeat missed, which the lease
    * allows for: the next one makes up for it, and a lease that was lost after all lets nothing be stored.
    */
  private def leaseLost(claim: FinalizeClaim): IO[Unit] =
    val stillHeld = FinalizeLease
      .renew(claim, instance, queue.lease)
      .transact(transactor)
      .handleErrorWith: error =>
        logger.warn(s"replay ${claim.replay}: finalize lease not renewed: ${error.getClass.getName}").as(true)
    (IO.sleep(queue.heartbeat) *> stillHeld).iterateWhile(identity).void

object Finalize:

  val MaxAttempts = 3

  /** Several times what the largest replay measured takes (docs/measurements.md). */
  private val BuildDeadline = 30.minutes

  /** @param description
    *   the cached description of a handler of an image, by image digest and handler; none when the image was never
    *   described. Its rules are the rules of the report
    * @param coverage
    *   the coverage of a replay that was started with coverage on, by replay id
    */
  def apply(
      transactor: Transactor[IO],
      instance: UUID,
      queue: QueueSettings,
      examplesPerGroup: Int,
      description: (Digest, String) => IO[Option[Description]],
      coverage: UUID => IO[CoverageOutcome]
  ): Finalize =
    val report = ReportBuilder(transactor, examplesPerGroup, description, coverage)
    new Finalize(transactor, instance, queue, report.build)
