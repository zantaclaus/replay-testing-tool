package replay.tool.coverage

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import io.circe.syntax.*
import replay.domain.{CoverageScope, Description}
import replay.tool.images.ImagePin
import replay.tool.queue.HourStatus
import replay.tool.settings.{ByteSize, ReplaySettings}

import java.nio.file.Path
import java.util.UUID
import scala.concurrent.duration.{DurationInt, FiniteDuration}

object CoverageFixtures:

  /** A pin no other test uses, so what one test keeps for its image is not there for another. */
  def newPin: IO[ImagePin] =
    IO.randomUUID.map(id => ImagePin("3f2a9c1d5b7e4f6a8c0d2e4f6a8b0c2d4e6f8a0b", s"sha256:$id"))

  def description(handler: String, scope: CoverageScope): Description =
    Description(handler, taskTypes = Set(handler), states = Set("priced"), coverage = scope, rules = Nil)

  def settings(engineClassPath: Path, describeDeadline: FiniteDuration = 30.seconds): ReplaySettings =
    ReplaySettings(
      lanes = 4,
      hoursInFlight = 2,
      runTimeLimit = 30.seconds,
      maxNonMatchRuns = 10_000,
      jvmHeap = ByteSize.megabytes(256),
      engineClassPath = engineClassPath,
      jacocoAgent = Path.of("jacocoagent.jar"),
      readyDeadline = 1.minute,
      readDeadline = 30.seconds,
      stopDeadline = 10.seconds,
      describeDeadline = describeDeadline
    )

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
