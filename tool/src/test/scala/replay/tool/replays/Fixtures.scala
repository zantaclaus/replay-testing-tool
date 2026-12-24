package replay.tool.replays

import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.{Hour, VerdictCounts}
import replay.tool.images.{Digest, Image, ImagePin}
import replay.tool.queue.{AttemptCause, HourStatus}

import java.time.Instant
import java.util.UUID

object Fixtures:

  val pin: ImagePin = ImagePin(
    commit = "7d3c0e5a9b1f4c2d8e6a0b3f5c7d9e1a2b4c6d80",
    digest = Digest.parse("sha256:b7e2d9c4a1f6e3b8d5c0a7f2e9b4d1c6a3f8e5b0d7c2a9f4e1b6d3c8a5f0e7b2").get
  )

  val supportedAdapterApi = 1

  def image(handlers: List[String] = List("allocate-order"), adapterApi: Int = supportedAdapterApi): Image =
    Image(pin, tag = Some("PR-128"), builtAt = Instant.parse("2026-12-01T00:00:00Z"), adapterApi, handlers)

  def hour(text: String): Hour = Hour.parse(text).get

  def request(
      from: String = "2026120800",
      to: String = "2026120802",
      handler: String = "allocate-order",
      lanes: Option[Int] = None,
      coverage: Option[Boolean] = None
  ): StartReplay = StartReplay("PR-128", handler, hour(from), hour(to), lanes, coverage)

  /** A name no other test uses, so a test finds its own rows in a database it shares. */
  def uniqueHandler(): String = s"handler-${UUID.randomUUID}"

  /** A row of `replay`. What is left out is what the database fills in. */
  final case class ReplayRow(
      id: UUID = UUID.randomUUID,
      handler: String = "allocate-order",
      commit: String = pin.commit,
      status: ReplayStatus = ReplayStatus.Queued,
      requestedAt: Option[Instant] = None,
      finishedAt: Option[Instant] = None,
      signOffReady: Option[Boolean] = None,
      report: Option[String] = None
  )

  def queuedHour(text: String): HourProgress = hourRow(text, HourStatus.Queued)

  def hourRow(
      text: String,
      status: HourStatus,
      counts: VerdictCounts = VerdictCounts.none,
      attempt: Int = 0
  ): HourProgress =
    HourProgress(
      hour(text),
      status,
      failure = None,
      attempt,
      runsDone = counts.runs,
      runsTotal = None,
      Totals(counts),
      claimedAt = None,
      finishedAt = None
    )

  def attempt(number: Int, cause: Option[AttemptCause]): AttemptTimings =
    val claimedAt = Instant.parse("2026-12-12T02:12:03Z")
    AttemptTimings(
      number,
      instance = UUID.fromString("5b0c7e1a-3d2f-4a6b-9c8d-1e2f3a4b5c6d"),
      claimedAt,
      endedAt = cause.as(claimedAt.plusSeconds(62)),
      cause,
      failure = None,
      claimMillis = Some(3020),
      imageMillis = Some(1840),
      jvmStartMillis = Some(9650),
      waitMillis = Some(310),
      replayMillis = cause.as(60480),
      saveMillis = cause.as(420)
    )

  def insert(replay: ReplayRow, hours: HourProgress*): ConnectionIO[UUID] =
    val row =
      sql"""INSERT INTO replay (id, handler, image_commit, image_digest, from_hour, to_hour, lanes, coverage, status,
                                requested_at, finished_at, sign_off_ready, report)
            VALUES (${replay.id}, ${replay.handler}, ${replay.commit}, ${pin.digest}, '2026120800', '2026120823', 8,
                    true, ${replay.status.word}, coalesce(${replay.requestedAt}::timestamptz, now()),
                    ${replay.finishedAt}, ${replay.signOffReady}, ${replay.report}::jsonb)""".update.run
    (row *> hours.toList.traverse_(insertHour(replay.id, _))).as(replay.id)

  private def insertHour(replay: UUID, hour: HourProgress): ConnectionIO[Int] =
    val counts = hour.totals.counts
    sql"""INSERT INTO replay_hour (replay_id, hour, status, failure, attempt, runs_done, runs_total, matched,
                                   expected_mismatch, mismatch, could_not_replay, replay_errors, claimed_at,
                                   finished_at)
          VALUES ($replay, ${hour.hour.text}, ${hour.status.word}, ${hour.failure.map(_.word)}, ${hour.attempt},
                  ${hour.runsDone}, ${hour.runsTotal}, ${counts.matched}, ${counts.expectedMismatch},
                  ${counts.mismatch}, ${counts.couldNotReplay}, ${counts.replayErrors}, ${hour.claimedAt},
                  ${hour.finishedAt})""".update.run

  def insertAttempt(replay: UUID, hour: String, attempt: AttemptTimings): ConnectionIO[Int] =
    sql"""INSERT INTO hour_attempt (replay_id, hour, number, instance, claimed_at, ended_at, cause, failure,
                                    claim_millis, image_millis, jvm_start_millis, wait_millis, replay_millis,
                                    save_millis)
          VALUES ($replay, $hour, ${attempt.number}, ${attempt.instance}, ${attempt.claimedAt}, ${attempt.endedAt},
                  ${attempt.cause.map(_.word)}, ${attempt.failure.map(_.word)}, ${attempt.claimMillis},
                  ${attempt.imageMillis}, ${attempt.jvmStartMillis}, ${attempt.waitMillis}, ${attempt.replayMillis},
                  ${attempt.saveMillis})""".update.run
