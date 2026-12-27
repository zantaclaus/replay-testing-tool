package replay.tool.replays

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import io.circe.Json
import io.circe.parser.parse
import io.circe.syntax.*
import replay.domain.VerdictCounts
import replay.protocol.HourFailure
import replay.tool.database.PostgresSuite
import replay.tool.queue.{AttemptCause, HourFailureCause, HourStatus}
import replay.tool.replays.Fixtures.*
import replay.tool.report.Report

import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.UUID

class ReplayDetailSpec extends PostgresSuite:

  private def replays = Replays(transactor, _ => IO.pure(Right(image())), lanes = 4, supportedAdapterApi)

  private def sampleReport: Json = reportOf(sample("replay.done.json"))

  private def sample(name: String): String = Files.readString(Path.of(sys.props("replay.contract")).resolve(name))

  private def reportOf(detail: String): Json = parse(detail).flatMap(_.hcursor.get[Json]("report")).toTry.get

  test("an id that names no replay has no detail and no timings"):
    val unknown = UUID.randomUUID

    assertIO(replays.find(unknown), None) *> assertIO(replays.timings(unknown), None)

  test("each hour is shown as it stands in the queue, in hour order"):
    val counts = VerdictCounts(matched = 41180, expectedMismatch = 322, mismatch = 44, couldNotReplay = 81, 6)
    val claimedAt = Instant.parse("2026-12-12T18:58:02Z")
    val finished = hourRow("2026120800", HourStatus.Finished, counts, attempt = 1)
      .copy(runsTotal = Some(counts.runs), claimedAt = Some(claimedAt), finishedAt = Some(claimedAt.plusSeconds(89)))
    val running = hourRow("2026120801", HourStatus.Running, attempt = 2)
      .copy(runsDone = 31200, runsTotal = Some(50140), claimedAt = Some(claimedAt))
    val failed = hourRow("2026120802", HourStatus.Failed, attempt = 1)
      .copy(failure = Some(HourFailureCause.Engine(HourFailure.NoExport)), finishedAt = Some(claimedAt))
    val queued = queuedHour("2026120803")

    for
      id <- insert(ReplayRow(status = ReplayStatus.Running), queued, failed, running, finished).transact(transactor)
      detail <- replays.find(id)
    yield
      assertEquals(detail.map(_.hours), Some(List(finished, running, failed, queued)))
      assertEquals(detail.map(_.replay.totals), Some(Totals(counts)))

  test("a replay whose report is not built yet is shown without one"):
    for
      id <- insert(ReplayRow(status = ReplayStatus.Running), queuedHour("2026120800")).transact(transactor)
      detail <- replays.find(id)
    yield assertEquals(detail.map(_.report), Some(None))

  test("the stored report is shown, and a field this version does not know is ignored"):
    val fromNewerVersion = sampleReport.mapObject(_.add("reviewedBy", Json.fromString("someone")))
    val replay = ReplayRow(status = ReplayStatus.Done, report = Some(fromNewerVersion.noSpaces))

    for
      id <- insert(replay).transact(transactor)
      detail <- replays.find(id)
    yield
      assertEquals(detail.flatMap(_.report), sampleReport.as[Report].toOption)
      assert(detail.flatMap(_.report).isDefined)

  test("a report stored when an id still passed for a name is shown, with the id read as any segment"):
    val current = sample("replay.done.coverage-off.json")
    val storedEarlier =
      current.replace(""""path" : "state:/lines/*/status"""", """"path" : "state:/lines/ABC-123/status"""")
    val replay = ReplayRow(status = ReplayStatus.Done, report = Some(reportOf(storedEarlier).noSpaces))

    for
      id <- insert(replay).transact(transactor)
      detail <- replays.find(id)
    yield
      assertNotEquals(storedEarlier, current)
      assertEquals(detail.flatMap(_.report), reportOf(current).as[Report].toOption)
      assert(detail.flatMap(_.report).isDefined)

  test("a report stored when replays still had a sign-off is shown without it"):
    val check =
      Json.obj(
        "finished" -> 24.asJson,
        "total" -> 24.asJson,
        "check" -> "every hour finished".asJson,
        "passed" -> true.asJson
      )
    val signOff = Json.obj("checks" -> List(check).asJson, "ready" -> true.asJson)
    val storedEarlier = sampleReport.mapObject(_.add("signOff", signOff))

    for
      id <- insert(ReplayRow(status = ReplayStatus.Done, report = Some(storedEarlier.noSpaces))).transact(transactor)
      detail <- replays.find(id)
    yield
      assertEquals(detail.flatMap(_.report), sampleReport.as[Report].toOption)
      assert(detail.flatMap(_.report).isDefined)

  test("a queued replay is shown with its place in the queue"):
    val ahead = ReplayRow(requestedAt = Some(Instant.parse("2001-01-01T00:00:00Z")))
    val queued = ReplayRow(requestedAt = Some(Instant.parse("2001-01-02T00:00:00Z")))

    for
      _ <- (insert(ahead, queuedHour("2026120800")) *> insert(queued, queuedHour("2026120800"))).transact(transactor)
      detail <- replays.find(queued.id)
    yield assertEquals(detail.flatMap(_.replay.queuePosition), Some(2))

  test("timings list every attempt of every claimed hour, first to latest, and leave out hours never claimed"):
    val lost = attempt(1, Some(AttemptCause.JvmLost)).copy(replayMillis = None, saveMillis = None)
    val failed = attempt(2, Some(AttemptCause.HourFailed))
      .copy(failure = Some(HourFailureCause.Engine(HourFailure.NoExport)), saveMillis = None)
    val saved = attempt(3, Some(AttemptCause.Saved))
    val inFlight = attempt(1, cause = None)
    val rows =
      for
        id <- insert(
          ReplayRow(status = ReplayStatus.Running),
          hourRow("2026120800", HourStatus.Finished, attempt = 3),
          hourRow("2026120801", HourStatus.Running, attempt = 1),
          queuedHour("2026120802")
        )
        _ <- insertAttempt(id, "2026120801", inFlight)
        _ <- List(saved, lost, failed).traverse_(insertAttempt(id, "2026120800", _))
      yield id

    for
      id <- rows.transact(transactor)
      timings <- replays.timings(id)
    yield assertEquals(
      timings,
      Some(
        ReplayTimings(
          List(
            HourAttempts(hour("2026120800"), List(lost, failed, saved)),
            HourAttempts(hour("2026120801"), List(inFlight))
          )
        )
      )
    )

  test("a replay no instance has claimed an hour of has timings of no hours"):
    for
      id <- insert(ReplayRow(), queuedHour("2026120800")).transact(transactor)
      timings <- replays.timings(id)
    yield assertEquals(timings, Some(ReplayTimings(Nil)))
