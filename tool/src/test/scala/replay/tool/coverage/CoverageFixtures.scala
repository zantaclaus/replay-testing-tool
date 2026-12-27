package replay.tool.coverage

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.syntax.*
import replay.domain.Fixtures.commit
import replay.domain.{CoverageScope, Description, Digest}
import replay.tool.images.ImagePin
import replay.tool.queue.HourStatus

import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

object CoverageFixtures:

  /** A pin no other test uses, so what one test keeps for its image is not there for another. */
  def newPin: IO[ImagePin] =
    IO.randomUUID.map: id =>
      ImagePin(commit("3f2a9c1d"), Digest.of(id.toString.getBytes(UTF_8)))

  def description(handler: String, scope: CoverageScope): Description =
    Description(handler, taskTypes = Set(handler), states = Set("priced"), coverage = scope, rules = Nil)

  /** One hour of a replay, as the queue left it. */
  final case class Hour(status: HourStatus, coverage: Option[Array[Byte]], coverageFailure: Option[String] = None)

  def finished(coverage: Array[Byte]): Hour = Hour(HourStatus.Finished, Some(coverage))

  /** Stores a replay of `handler` with these hours and gives its id. */
  def replay(pin: ImagePin, handler: String, coverage: Boolean, hours: Hour*): ConnectionIO[UUID] =
    val id = UUID.randomUUID
    val firstHour = 2026120800
    val stored =
      sql"""INSERT INTO replay (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage)
            VALUES ($id, $handler, ${pin.commit}, ${pin.digest}, ${firstHour.toString},
                    ${(firstHour + hours.size).toString}, 4, $coverage)""".update.run
    val storedHours = hours.toList.zipWithIndex.traverse_ : (hour, index) =>
      sql"""INSERT INTO replay_hour (replay_id, hour, status, coverage, coverage_failure)
            VALUES ($id, ${(firstHour + index).toString}, ${hour.status.word}, ${hour.coverage},
                    ${hour.coverageFailure})""".update.run
    (stored *> storedHours).as(id)

  def storeDescription(pin: ImagePin, description: Description): ConnectionIO[Int] =
    sql"""INSERT INTO handler_description (image_digest, handler, description)
          VALUES (${pin.digest}, ${description.handler}, ${description.asJson.noSpaces}::jsonb)""".update.run
