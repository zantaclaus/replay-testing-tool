package replay.tool.replays

import cats.data.{EitherT, OptionT}
import cats.effect.IO
import cats.syntax.all.*
import doobie.Transactor
import doobie.implicits.*
import io.circe.parser.decode
import replay.domain.Hour
import replay.tool.images.Image
import replay.tool.report.Report

import java.util.UUID

/** Starting, listing, reading and stopping replays. Everything is read from and written to the database, so every
  * instance gives the same answer.
  *
  * @param resolveImage
  *   from an image reference (a commit, a `PR-<n>` tag or a pin) to the image it names now
  * @param lanes
  *   runs replayed at once, kept with every replay this instance starts
  * @param supportedAdapterApi
  *   the newest adapter-api version this tool's engine speaks
  */
final class Replays(
    transactor: Transactor[IO],
    resolveImage: String => IO[Either[ImageProblem, Image]],
    lanes: Int,
    supportedAdapterApi: Int
):

  /** Checks the request, pins its image, and queues the replay with one hour row per hour, in one transaction. */
  def start(request: StartReplay): IO[Either[StartRefusal, ReplayStarted]] =
    val started =
      for
        _ <- EitherT.fromEither[IO](StartChecks.range(request))
        image <- EitherT(resolveImage(request.image)).leftMap(StartRefusal.NoImage(_))
        _ <- EitherT.fromEither[IO](StartChecks.image(request, image, supportedAdapterApi))
        id <- EitherT.liftF(IO.randomUUID)
        replay = NewReplay(
          id,
          request.handler,
          image.pin,
          request.from,
          request.to,
          lanes,
          request.coverage.getOrElse(true)
        )
        _ <- EitherT.liftF(ReplayChanges.insert(replay).transact(transactor))
      yield ReplayStarted(id)
    started.value

  /** The newest replays that pass the filter, without their reports. */
  def list(filter: ReplayFilter): IO[ReplayList] =
    ReplayQueries
      .list(filter)
      .to[List]
      .transact(transactor)
      .map: latest =>
        ReplayList(latest.take(ReplayQueries.ListLimit), more = latest.sizeIs > ReplayQueries.ListLimit)

  /** None for an id that names no replay. */
  def find(id: UUID): IO[Option[ReplayDetail]] =
    val stored =
      for
        summary <- OptionT(ReplayQueries.summary(id).option)
        hours <- OptionT.liftF(ReplayQueries.hours(id).to[List])
        report <- OptionT.liftF(ReplayQueries.report(id).unique)
      yield (summary, hours, report)
    stored.value
      .transact(transactor)
      .flatMap(_.traverse: (summary, hours, report) =>
        report.traverse(readReport).map(ReplayDetail(summary, hours, _)))

  def exists(id: UUID): IO[Boolean] = ReplayQueries.exists(id).unique.transact(transactor)

  /** Fails for an id that names no replay: it is asked for replays that are being replayed or finalized. */
  def subject(id: UUID): IO[ReplaySubject] = ReplayQueries.subject(id).unique.transact(transactor)

  def stop(id: UUID): IO[Either[StopRefusal, Unit]] = ReplayChanges.stop(id).transact(transactor)

  /** None for an id that names no replay. */
  def timings(id: UUID): IO[Option[ReplayTimings]] =
    val stored =
      for
        exists <- ReplayQueries.exists(id).unique
        attempts <- ReplayQueries.attempts(id).to[List]
      yield Option.when(exists)(attempts)
    stored.transact(transactor).map(_.map(byHour))

  /** A report holds run ids, and a parser's message may quote what it read, so only the failure's class is kept. */
  private def readReport(json: String): IO[Report] =
    IO.fromEither(decode[Report](json).leftMap(failure => IllegalStateException(failure.getClass.getName)))

  private def byHour(attempts: List[(Hour, AttemptTimings)]): ReplayTimings =
    ReplayTimings(attempts.groupMap(_._1)(_._2).toList.sortBy(_._1).map(HourAttempts(_, _)))
