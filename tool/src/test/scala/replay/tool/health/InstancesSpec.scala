package replay.tool.health

import cats.effect.IO
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.tool.database.PostgresSuite
import replay.tool.settings.QueueSettings

import java.util.UUID
import scala.concurrent.duration.DurationInt

class InstancesSpec extends PostgresSuite:

  private val queue = QueueSettings(hourAttempts = 3, lease = 30.seconds, heartbeat = 100.millis, poll = 2.seconds)

  private def registered(instance: UUID, hoursInFlight: Int = 2) =
    Instances.registered(transactor, instance, hoursInFlight, queue)

  private def hoursInFlight(instance: UUID): IO[Option[Int]] =
    sql"SELECT hours_in_flight FROM instance WHERE id = $instance".query[Int].option.transact(transactor)

  private def renewed(instance: UUID): IO[Boolean] =
    sql"SELECT heartbeat_at > started_at FROM instance WHERE id = $instance"
      .query[Boolean]
      .option
      .transact(transactor)
      .map(_.contains(true))

  private def goneInstance: IO[UUID] =
    val id = UUID.randomUUID
    sql"INSERT INTO instance (id, hours_in_flight, heartbeat_at) VALUES ($id, 2, now() - interval '1 hour')".update.run
      .transact(transactor)
      .as(id)

  private def eventually(condition: IO[Boolean]): IO[Unit] =
    (IO.sleep(20.millis) *> condition).iterateUntil(identity).timeout(10.seconds).void

  test("a registered instance is in the registry with the hours it can keep in flight"):
    val instance = UUID.randomUUID

    assertIO(registered(instance, hoursInFlight = 3).surround(hoursInFlight(instance)), Some(3))

  test("an instance that stops is taken out of the registry"):
    val instance = UUID.randomUUID

    assertIO(registered(instance).use_ *> hoursInFlight(instance), None)

  test("a registered instance keeps renewing its heartbeat"):
    val instance = UUID.randomUUID

    registered(instance).surround(eventually(renewed(instance)))

  test("an instance that the registry lost is back at its next heartbeat"):
    val instance = UUID.randomUUID
    val lose = sql"DELETE FROM instance WHERE id = $instance".update.run.transact(transactor)

    registered(instance).surround(lose *> eventually(hoursInFlight(instance).map(_.isDefined)))

  test("an instance that starts clears away the instances whose heartbeat is older than the lease"):
    for
      gone <- goneInstance
      left <- registered(UUID.randomUUID).surround(hoursInFlight(gone))
    yield assertEquals(left, None)
