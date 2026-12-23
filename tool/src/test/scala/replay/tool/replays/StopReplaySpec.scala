package replay.tool.replays

import cats.effect.IO
import doobie.ConnectionIO
import doobie.implicits.*
import replay.tool.api.ErrorWord
import replay.tool.database.PostgresSuite
import replay.tool.queue.{AttemptCause, HourStatus}
import replay.tool.replays.Fixtures.*

import java.util.UUID

class StopReplaySpec extends PostgresSuite:

  private def replays = Replays(transactor, _ => IO.pure(Right(image())), defaultLanes = 4, supportedAdapterApi)

  private def stopped(rows: ConnectionIO[UUID]): IO[(Either[StopRefusal, Unit], ReplayDetail)] =
    for
      id <- rows.transact(transactor)
      answer <- replays.stop(id)
      detail <- replays.find(id)
    yield (answer, detail.get)

  private def hourStatuses(detail: ReplayDetail): List[HourStatus] = detail.hours.map(_.status)

  test("stopping a queued replay stops it and every one of its hours at once"):
    stopped(insert(ReplayRow(), queuedHour("2026120800"), queuedHour("2026120801"))).map: (answer, detail) =>
      assertEquals(answer, Right(()))
      assertEquals(detail.replay.status, ReplayStatus.Stopped)
      assertEquals(hourStatuses(detail), List(HourStatus.Stopped, HourStatus.Stopped))
      assert(detail.hours.forall(_.finishedAt.isDefined))

  test("stopping a running replay stops its queued and running hours and leaves the ended ones as they are"):
    val rows = insert(
      ReplayRow(status = ReplayStatus.Running),
      hourRow("2026120800", HourStatus.Finished, attempt = 1),
      hourRow("2026120801", HourStatus.Failed, attempt = 3),
      hourRow("2026120802", HourStatus.Running, attempt = 1),
      queuedHour("2026120803")
    )

    stopped(rows).map: (answer, detail) =>
      assertEquals(answer, Right(()))
      assertEquals(detail.replay.status, ReplayStatus.Stopped)
      assertEquals(
        hourStatuses(detail),
        List(HourStatus.Finished, HourStatus.Failed, HourStatus.Stopped, HourStatus.Stopped)
      )

  test("the attempt of a running hour ends as stopped, and an attempt that had ended keeps its cause"):
    val rows =
      for
        id <- insert(
          ReplayRow(status = ReplayStatus.Running),
          hourRow("2026120800", HourStatus.Finished, attempt = 1),
          hourRow("2026120801", HourStatus.Running, attempt = 2)
        )
        _ <- insertAttempt(id, "2026120800", attempt(1, Some(AttemptCause.Saved)))
        _ <- insertAttempt(id, "2026120801", attempt(1, Some(AttemptCause.JvmLost)))
        _ <- insertAttempt(id, "2026120801", attempt(2, cause = None))
      yield id

    for
      id <- rows.transact(transactor)
      _ <- replays.stop(id)
      timings <- replays.timings(id)
    yield
      val attempts = timings.toList.flatMap(_.hours).flatMap(_.attempts)
      assertEquals(
        attempts.map(_.cause),
        List(Some(AttemptCause.Saved), Some(AttemptCause.JvmLost), Some(AttemptCause.Stopped))
      )
      assert(attempts.forall(_.endedAt.isDefined))

  test("a stopped replay is not finished yet, so that finalize still builds its report"):
    stopped(insert(ReplayRow(), queuedHour("2026120800"))).map: (_, detail) =>
      assertEquals(detail.replay.finishedAt, None)

  test("a stopped replay is no longer in the queue"):
    stopped(insert(ReplayRow(), queuedHour("2026120800"))).map: (_, detail) =>
      assertEquals(detail.replay.queuePosition, None)

  test("stopping a stopped replay succeeds and changes nothing"):
    for
      id <- insert(ReplayRow(), queuedHour("2026120800")).transact(transactor)
      _ <- replays.stop(id)
      first <- replays.find(id)
      again <- replays.stop(id)
      second <- replays.find(id)
    yield
      assertEquals(again, Right(()))
      assertEquals(second, first)

  test("stopping a running replay whose hours have all ended is refused and changes nothing"):
    val rows = insert(
      ReplayRow(status = ReplayStatus.Running),
      hourRow("2026120800", HourStatus.Finished, attempt = 1),
      hourRow("2026120801", HourStatus.Failed, attempt = 3)
    )

    stopped(rows).map: (answer, detail) =>
      assertEquals(answer, Left(StopRefusal.ReplayEnded))
      assertEquals(detail.replay.status, ReplayStatus.Running)
      assertEquals(hourStatuses(detail), List(HourStatus.Finished, HourStatus.Failed))

  for status <- List(ReplayStatus.Finalizing, ReplayStatus.Done, ReplayStatus.Failed) do
    test(s"stopping a replay that is ${status.word} is refused and changes nothing"):
      stopped(insert(ReplayRow(status = status), hourRow("2026120800", HourStatus.Finished, attempt = 1))).map:
        (answer, detail) =>
          assertEquals(answer, Left(StopRefusal.ReplayEnded))
          assertEquals(detail.replay.status, status)

  test("stopping an id that names no replay is refused"):
    assertIO(replays.stop(UUID.randomUUID), Left(StopRefusal.UnknownReplay))

  test("an unknown replay is not found, and a replay that already ended is a conflict"):
    assertEquals(StopRefusal.UnknownReplay.error, ErrorWord.UnknownReplay)
    assertEquals(StopRefusal.ReplayEnded.error, ErrorWord.ReplayEnded)
