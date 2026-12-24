package replay.tool.replays

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Hour
import replay.tool.database.StoredWords.given

import java.util.UUID

/** What is written of replays: starting one and stopping one, each in one transaction. */
private[replays] object ReplayChanges:

  /** The replay and one queued hour for each hour of its range. */
  def insert(replay: NewReplay): ConnectionIO[Unit] =
    val row =
      sql"""INSERT INTO replay (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage)
            VALUES (${replay.id}, ${replay.handler}, ${replay.image.commit}, ${replay.image.digest}, ${replay.from},
                    ${replay.to}, ${replay.lanes}, ${replay.coverage})""".update.run
    val hours = Update[(UUID, Hour)]("INSERT INTO replay_hour (replay_id, hour) VALUES (?, ?)")
      .updateMany(replay.from.to(replay.to).map(replay.id -> _))
    (row *> hours).void

  /** Stops the hours that have not ended, and the replay with them. The replay's `finished_at` stays empty: that is
    * what lets finalize claim it and build the report of the hours that finished, which for a replay stopped before its
    * first hour is a report of none. Stopping a stopped replay changes nothing.
    */
  def stop(id: UUID): ConnectionIO[Either[StopRefusal, Unit]] =
    lockedStatus(id).flatMap:
      case None => StopRefusal.UnknownReplay.asLeft.pure
      case Some(ReplayStatus.Stopped) => ().asRight.pure
      case Some(from @ (ReplayStatus.Queued | ReplayStatus.Running)) =>
        stopHours(id).flatMap:
          case 0 => StopRefusal.ReplayEnded.asLeft.pure
          case _ => (markStopped(id, from) *> endAttempts(id)).as(().asRight)
      case Some(_) => StopRefusal.ReplayEnded.asLeft.pure

  /** Holding the row makes two stops of one replay take turns. */
  private def lockedStatus(id: UUID): ConnectionIO[Option[ReplayStatus]] =
    sql"SELECT status FROM replay WHERE id = $id FOR UPDATE".query[ReplayStatus].option

  private def stopHours(id: UUID): ConnectionIO[Int] =
    sql"""UPDATE replay_hour SET status = 'stopped', finished_at = now()
          WHERE replay_id = $id AND status IN ('queued', 'running')""".update.run

  private def markStopped(id: UUID, from: ReplayStatus): ConnectionIO[Int] =
    sql"UPDATE replay SET status = 'stopped' WHERE id = $id AND status = $from".update.run

  /** Only the attempt of an hour that was running is still open. Its holder learns of the stop at its next heartbeat; a
    * holder that died is not needed for the attempt to end.
    */
  private def endAttempts(id: UUID): ConnectionIO[Int] =
    sql"""UPDATE hour_attempt SET ended_at = now(), cause = 'stopped'
          WHERE replay_id = $id AND ended_at IS NULL""".update.run
