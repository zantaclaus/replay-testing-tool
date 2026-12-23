package replay.tool.replays

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import replay.domain.VerdictCounts
import replay.tool.database.PostgresSuite
import replay.tool.queue.HourStatus
import replay.tool.replays.Fixtures.*

import java.time.Instant
import java.util.UUID

class ReplayListSpec extends PostgresSuite:

  private def replays = Replays(transactor, _ => IO.pure(Right(image())), defaultLanes = 4, supportedAdapterApi)

  private def inserted(rows: ReplayRow*): IO[Unit] = rows.toList.traverse_(insert(_)).transact(transactor)

  private def listed(filter: ReplayFilter): IO[List[ReplaySummary]] = replays.list(filter).map(_.replays)

  private def idsListed(filter: ReplayFilter): IO[List[UUID]] = listed(filter).map(_.map(_.id))

  private def at(time: String): Option[Instant] = Some(Instant.parse(time))

  test("the list shows the newest replay first"):
    val handler = uniqueHandler()
    val oldest = ReplayRow(handler = handler, requestedAt = at("2026-12-10T08:00:00Z"))
    val middle = ReplayRow(handler = handler, requestedAt = at("2026-12-11T08:00:00Z"))
    val newest = ReplayRow(handler = handler, requestedAt = at("2026-12-12T08:00:00Z"))

    inserted(middle, newest, oldest) *>
      assertIO(idsListed(ReplayFilter(handler = Some(handler))), List(newest.id, middle.id, oldest.id))

  test("the list stops at the newest 100 replays"):
    val handler = uniqueHandler()
    val oldest = ReplayRow(handler = handler, requestedAt = at("2026-12-01T00:00:00Z"))
    val newer = List.fill(100)(ReplayRow(handler = handler, requestedAt = at("2026-12-02T00:00:00Z")))

    for
      _ <- inserted(oldest :: newer*)
      ids <- idsListed(ReplayFilter(handler = Some(handler)))
    yield
      assertEquals(ids.size, 100)
      assert(!ids.contains(oldest.id))

  test("the list is read without the report, which can be many megabytes"):
    assert(!ReplayQueries.list(ReplayFilter()).sql.contains("report"))

  test("the status filter lets through only replays in that status"):
    val handler = uniqueHandler()
    val queued = ReplayRow(handler = handler, status = ReplayStatus.Queued)
    val done = ReplayRow(handler = handler, status = ReplayStatus.Done)

    inserted(queued, done) *>
      assertIO(idsListed(ReplayFilter(status = Some(ReplayStatus.Done), handler = Some(handler))), List(done.id))

  test("the handler filter lets through only the handler of that whole name"):
    val handler = uniqueHandler()
    val named = ReplayRow(handler = handler)
    val longerName = ReplayRow(handler = s"$handler-v2")

    inserted(named, longerName) *> assertIO(idsListed(ReplayFilter(handler = Some(handler))), List(named.id))

  test("q finds a replay by the start of its id"):
    val replay = ReplayRow()

    inserted(replay, ReplayRow()) *>
      assertIO(idsListed(ReplayFilter(q = Some(replay.id.toString.take(18).toUpperCase))), List(replay.id))

  test("q finds a replay by the start of its commit"):
    val commit = UUID.randomUUID.toString.replace("-", "") + "0a1b2c3d"
    val replay = ReplayRow(commit = commit)

    inserted(replay, ReplayRow()) *> assertIO(idsListed(ReplayFilter(q = Some(commit.take(12)))), List(replay.id))

  test("q finds a replay by a part of its handler's name, whatever the case"):
    val handler = uniqueHandler()
    val replay = ReplayRow(handler = handler)

    inserted(replay, ReplayRow()) *>
      assertIO(idsListed(ReplayFilter(q = Some(handler.drop(3).toUpperCase))), List(replay.id))

  test("q takes a percent sign as a percent sign"):
    val handler = uniqueHandler()

    inserted(ReplayRow(handler = handler)) *>
      assertIO(idsListed(ReplayFilter(handler = Some(handler), q = Some("%"))), Nil)

  test("a replay's totals are the sums of its hours, and its hours are counted by status"):
    val handler = uniqueHandler()
    val first = VerdictCounts(matched = 100, expectedMismatch = 5, mismatch = 3, couldNotReplay = 2, replayErrors = 1)
    val second = VerdictCounts(matched = 40, expectedMismatch = 0, mismatch = 1, couldNotReplay = 0, replayErrors = 0)
    val replay = insert(
      ReplayRow(handler = handler, status = ReplayStatus.Running),
      hourRow("2026120800", HourStatus.Finished, first),
      hourRow("2026120801", HourStatus.Finished, second),
      hourRow("2026120802", HourStatus.Running),
      hourRow("2026120803", HourStatus.Failed),
      hourRow("2026120804", HourStatus.Stopped),
      queuedHour("2026120805"),
      queuedHour("2026120806")
    )

    for
      _ <- replay.transact(transactor)
      summaries <- listed(ReplayFilter(handler = Some(handler)))
    yield
      assertEquals(summaries.map(_.totals), List(Totals(first + second)))
      assertEquals(
        summaries.map(_.hours),
        List(HourStatusCounts(total = 7, queued = 2, running = 1, finished = 2, failed = 1, stopped = 1))
      )

  test("a replay says whether it is ready to sign off once its report has said so"):
    val handler = uniqueHandler()
    val ready = ReplayRow(handler = handler, status = ReplayStatus.Done, signOffReady = Some(true))
    val notReady = ReplayRow(handler = handler, status = ReplayStatus.Done, signOffReady = Some(false))
    val noReportYet = ReplayRow(handler = handler, status = ReplayStatus.Running)

    for
      _ <- inserted(ready, notReady, noReportYet)
      summaries <- listed(ReplayFilter(handler = Some(handler)))
    yield assertEquals(
      summaries.map(summary => summary.id -> summary.readyToSignOff).toMap,
      Map(ready.id -> Some(true), notReady.id -> Some(false), noReportYet.id -> None)
    )

  // Requested long before every other replay of this suite, so only these five are in each other's way.
  test("a queued replay's position counts the older replays that still have hours to replay"):
    val handler = uniqueHandler()
    def replay(status: ReplayStatus, requestedAt: String) =
      ReplayRow(handler = handler, status = status, requestedAt = at(requestedAt))
    val running = replay(ReplayStatus.Running, "2001-01-01T00:00:00Z")
    val done = replay(ReplayStatus.Done, "2001-01-02T00:00:00Z").copy(finishedAt = at("2001-01-02T01:00:00Z"))
    val stopped = replay(ReplayStatus.Stopped, "2001-01-03T00:00:00Z")
    val next = replay(ReplayStatus.Queued, "2001-01-04T00:00:00Z")
    val afterNext = replay(ReplayStatus.Queued, "2001-01-05T00:00:00Z")
    val rows =
      insert(running, hourRow("2026120800", HourStatus.Running), queuedHour("2026120801")) *>
        insert(done, hourRow("2026120800", HourStatus.Finished)) *>
        insert(stopped, hourRow("2026120800", HourStatus.Stopped)) *>
        insert(next, queuedHour("2026120800")) *>
        insert(afterNext, queuedHour("2026120800"))

    for
      _ <- rows.transact(transactor)
      summaries <- listed(ReplayFilter(handler = Some(handler)))
    yield assertEquals(
      summaries.map(summary => summary.id -> summary.queuePosition).toMap,
      Map(running.id -> None, done.id -> None, stopped.id -> None, next.id -> Some(2), afterNext.id -> Some(3))
    )
