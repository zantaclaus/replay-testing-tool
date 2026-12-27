package replay.tool.report

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Digest
import replay.tool.database.Interval

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** Deletes what the database no longer needs.
  *
  * The kept non-Match runs and the execution data of a replay are read by finalize alone and are by far the most of
  * what a replay stores, so they go as soon as the replay has ended. The replay itself, with its report, goes when it
  * has been kept for as long as the settings say.
  *
  * @param keepReplays
  *   none to keep replays for ever
  */
final class Cleanup(transactor: Transactor[IO], keepReplays: Option[FiniteDuration]):

  /** Deletes the finalize inputs of one replay, or else one replay that is past its time. For every instance's poll.
    * Two instances at the same replay do no harm: what the first has deleted the second does not find.
    *
    * @return
    *   whether there was anything to delete
    */
  val deleteOne: IO[Boolean] =
    Cleanup.replayWithInputs.option
      .transact(transactor)
      .flatMap:
        case Some(replay) => deleteInputs(replay).as(true)
        case None => keepReplays.fold(IO.pure(false))(Cleanup.deleteExpired(_).transact(transactor))

  /** An hour at a time, so that no statement gets near the statement timeout however long the replay is. */
  private def deleteInputs(replay: UUID): IO[Unit] =
    for
      hours <- Cleanup.hoursOf(replay).to[List].transact(transactor)
      _ <- hours.traverse_(hour => Cleanup.deleteInputs(replay, hour).transact(transactor))
      _ <- sql"UPDATE replay SET inputs_deleted = true WHERE id = $replay".update.run.transact(transactor)
    yield ()

object Cleanup:

  private val replayWithInputs: Query0[UUID] =
    sql"""SELECT id FROM replay WHERE finished_at IS NOT NULL AND NOT inputs_deleted
          ORDER BY finished_at LIMIT 1""".query[UUID]

  private def hoursOf(replay: UUID): Query0[String] =
    sql"SELECT hour FROM replay_hour WHERE replay_id = $replay ORDER BY hour".query[String]

  private def deleteInputs(replay: UUID, hour: String): ConnectionIO[Unit] =
    for
      _ <- sql"DELETE FROM non_match_run WHERE replay_id = $replay AND hour = $hour".update.run
      _ <- sql"""UPDATE replay_hour SET coverage = NULL
                 WHERE replay_id = $replay AND hour = $hour AND coverage IS NOT NULL""".update.run
    yield ()

  /** @return
    *   whether a replay was deleted; with it goes what is kept of its image, unless another replay has the image
    */
  private def deleteExpired(keep: FiniteDuration): ConnectionIO[Boolean] =
    val replay =
      sql"""DELETE FROM replay
            WHERE id = (
              SELECT id FROM replay
              WHERE inputs_deleted AND finished_at < now() - ${Interval.of(keep)}
              ORDER BY finished_at
              LIMIT 1
              FOR UPDATE SKIP LOCKED)
            RETURNING image_digest""".query[Digest].option
    replay.flatTap(_.traverse_(deleteUnusedImage)).map(_.isDefined)

  private def deleteUnusedImage(image: Digest): ConnectionIO[Unit] =
    val unused = fr"image_digest = $image AND NOT EXISTS (SELECT FROM replay WHERE image_digest = $image)"
    for
      _ <- (fr"DELETE FROM image_source WHERE" ++ unused).update.run
      _ <- (fr"DELETE FROM handler_description WHERE" ++ unused).update.run
    yield ()
