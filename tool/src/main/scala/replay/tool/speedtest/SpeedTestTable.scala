package replay.tool.speedtest

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.parser.decode
import io.circe.syntax.*
import replay.domain.Hour
import replay.tool.speedtest.SpeedTestStatus.{Done, Failed, Running}

import java.util.UUID
import scala.concurrent.duration.FiniteDuration

/** The statements on `speed_test`, the only thing a speed test writes. */
private[speedtest] object SpeedTestTable:

  private val Listed = 100

  private def fixedWord[A](values: Array[A])(word: A => String): Meta[A] =
    Meta[String].tiemap(text => values.find(word(_) == text).toRight("not one of the fixed words"))(word)

  private given Meta[SpeedTestSource] = fixedWord(SpeedTestSource.values)(_.word)
  private given Meta[SpeedTestStatus] = fixedWord(SpeedTestStatus.values)(_.word)
  private given Meta[SpeedTestFailure] = fixedWord(SpeedTestFailure.values)(_.word)
  private given Meta[Hour] = Meta[String].tiemap(Hour.parse(_).toRight("not an hour"))(_.text)
  private given Get[List[StepTiming]] =
    Get[String].temap(decode[List[StepTiming]](_).leftMap(_ => "not step timings"))

  def insert(id: UUID, request: StartSpeedTest, holder: UUID): ConnectionIO[Int] =
    sql"""INSERT INTO speed_test (id, source, hour, holder)
          VALUES ($id, ${request.source}, ${request.hour}, $holder)""".update.run

  def renew(id: UUID): ConnectionIO[Int] =
    sql"UPDATE speed_test SET heartbeat_at = now() WHERE id = $id AND status = $Running".update.run

  def finish(id: UUID, measured: Measurement): ConnectionIO[Int] =
    val status = measured.counted.fold(_ => Failed, _ => Done)
    val counted = measured.counted.toOption
    sql"""UPDATE speed_test
          SET status = $status,
              failure = ${measured.counted.left.toOption},
              finished_at = now(),
              rows = ${counted.map(_.rows)},
              bytes = ${counted.map(_.bytes)},
              steps = ${measured.steps.asJson.noSpaces}::jsonb
          WHERE id = $id AND status = $Running""".update.run

  def find(id: UUID, lease: FiniteDuration): ConnectionIO[Option[SpeedTest]] =
    (select(lease) ++ fr"WHERE id = $id").query[(SpeedTest, Boolean)].map(asRead).option

  def newest(lease: FiniteDuration): ConnectionIO[List[SpeedTest]] =
    (select(lease) ++ fr"ORDER BY requested_at DESC, id LIMIT $Listed").query[(SpeedTest, Boolean)].map(asRead).to[List]

  /** A test with its holder's word on it: whether the holder has stopped renewing for longer than the lease. */
  private def select(lease: FiniteDuration): Fragment =
    fr"""SELECT id, source, hour, status, failure, requested_at, finished_at, rows, bytes,
                coalesce(steps::text, '[]'),
                heartbeat_at < now() - ${lease.toMillis} * interval '1 millisecond'
         FROM speed_test"""

  /** Nobody is left to end a running test whose holder is gone, so it is read as failed and the row stays as it is. */
  private def asRead(stored: SpeedTest, holderGone: Boolean): SpeedTest =
    if stored.status == Running && holderGone then
      stored.copy(status = Failed, failure = Some(SpeedTestFailure.InstanceLost))
    else stored
