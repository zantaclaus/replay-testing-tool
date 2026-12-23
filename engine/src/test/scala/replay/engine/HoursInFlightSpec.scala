package replay.engine

import io.circe.Json
import munit.FunSuite
import replay.domain.{Hour, VerdictCounts}
import replay.engine.fixture.EngineHarness.{attempt, attemptOf, ends, hour, inMemory}
import replay.engine.fixture.{EngineHarness, Runs}
import replay.engine.hour.HourRuns
import replay.engine.lanes.EngineThreads
import replay.protocol.{FromEngine, HourFailure}
import replay.recording.{ExportFailure, PositionedRun, RecordedRun}

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CountDownLatch, TimeUnit}
import scala.concurrent.duration.DurationInt

class HoursInFlightSpec extends FunSuite:

  private def faithful(count: Int): Vector[RecordedRun] =
    Vector.tabulate(count)(number => Runs.faithful(s"run-$number"))

  private def mismatches(count: Int): Vector[RecordedRun] =
    faithful(count).map(_.copy(output = Runs.output(Nil, Json.obj("total" -> Json.fromInt(-1)))))

  private def allMatch(runs: Long): VerdictCounts =
    VerdictCounts(matched = runs, expectedMismatch = 0, mismatch = 0, couldNotReplay = 0, replayErrors = 0)

  private def engineOn(source: Hour => Either[ExportFailure, HourRuns], lanes: Int = 2): EngineHarness =
    new EngineHarness(lanes, source, () => None)

  private def awaitHalt(engine: EngineHarness): List[Int] =
    val deadline = System.nanoTime() + 10.seconds.toNanos
    while engine.halted.isEmpty && System.nanoTime() < deadline do Thread.sleep(10)
    engine.halted

  test("an hour ends with its non-Match runs, then its coverage data, then HourDone"):
    val coverage = Array.tabulate[Byte](64)(_.toByte)
    val engine =
      new EngineHarness(lanes = 2, _ => Right(inMemory(Vector(faithful(20) ++ mismatches(20)))), () => Some(coverage))

    val replayed = engine.replay(attempt("2026120109"))

    val kinds = replayed.frames.collect:
      case _: FromEngine.NonMatchRuns => "non-Match runs"
      case _: FromEngine.Coverage => "coverage"
      case _: FromEngine.HourDone => "done"
    assertEquals(kinds, List("non-Match runs", "coverage", "done"))
    assertEquals(replayed.done.coverageChunks, 1)
    assertEquals(
      replayed.frames.collect { case FromEngine.Coverage(_, chunk) => chunk.bytes.toList },
      List(coverage.toList)
    )

  test("an hour replayed without the JaCoCo agent sends no coverage and says so"):
    val replayed =
      EngineHarness(lanes = 2, Map(hour("2026120109") -> Vector(faithful(20)))).replay(attempt("2026120109"))

    assertEquals(replayed.done.coverageChunks, 0)
    assertEquals(replayed.frames.collect { case coverage: FromEngine.Coverage => coverage }, Nil)

  test("progress is reported while an hour is replayed, with the hour's number of runs"):
    val slow = Runs.faithful("slow").copy(input = Runs.input(Nil, Json.obj(), ending = "hang"))
    val engine = EngineHarness(lanes = 1, Map(hour("2026120109") -> Vector(faithful(9) :+ slow)))

    val replayed = engine.replay(attempt("2026120109"), runTimeLimit = 2500.millis)

    val progress = replayed.frames.collect { case FromEngine.Progress(_, done, total) => (done, total) }
    assert(progress.nonEmpty)
    assert(progress.forall((done, total) => done <= 9 && total == 10), progress)

  test("a reader waits for the lanes: while they are busy it reads no further than the row group it holds"):
    val rowGroupsRead = new AtomicInteger
    val slow = Runs.faithful("slow").copy(input = Runs.input(Nil, Json.obj(), ending = "hang"))
    def counted(runs: HourRuns): HourRuns =
      runs.copy(rowGroups = runs.rowGroups.map { rowGroup => rowGroupsRead.incrementAndGet(); rowGroup })
    val engine =
      engineOn(_ => Right(counted(inMemory(Vector(faithful(1) ++ Vector(slow) ++ faithful(4998))))), lanes = 1)

    engine.start(attempt("2026120109"))
    val firstProgress = engine.framesUntil { case _: FromEngine.Progress => true }
    val readWhileBusy = rowGroupsRead.get
    val frames = engine.framesUntil(ends(attempt("2026120109")))

    assertEquals(firstProgress, List(FromEngine.Progress(attempt("2026120109"), runsDone = 1, runsTotal = 5000)))
    assertEquals(readWhileBusy, 1)
    assertEquals(frames.collectFirst { case done: FromEngine.HourDone => done.counts.runs }, Some(5000L))

  test("each lane replays its first run once more, before the clock runs, to warm up"):
    val engine = EngineHarness(lanes = 1, Map(hour("2026120109") -> Vector(faithful(5))))

    val replayed = engine.replay(attempt("2026120109"))

    assertEquals(replayed.done.counts, allMatch(5))
    assertEquals(engine.replays.get, 5 + 1)

  test("the time before the first run is waiting, not replaying"):
    val engine = engineOn: _ =>
      Thread.sleep(300)
      Right(inMemory(Vector(faithful(5))))

    val timings = engine.replay(attempt("2026120109")).done.timings

    assert(timings.waiting >= 300.millis, timings)
    assert(timings.replaying < timings.waiting, timings)

  test("an hour with no export fails as no export, which is not retried"):
    val replayed = EngineHarness(lanes = 2, Map.empty).replay(attempt("2026120109"))

    assertEquals(replayed.frames, List(FromEngine.HourFailed(attempt("2026120109"), HourFailure.NoExport)))
    assert(!HourFailure.NoExport.retryable)

  test("an hour whose data file cannot be read fails as unreadable export"):
    val engine = engineOn(_ => Left(ExportFailure.Unreadable("java.lang.RuntimeException")))

    val replayed = engine.replay(attempt("2026120109"))

    assertEquals(replayed.frames.last, FromEngine.HourFailed(attempt("2026120109"), HourFailure.UnreadableExport))

  test("a read that fails part-way fails the hour as bucket unreachable, and the next hour is replayed"):
    val broken = hour("2026120109")
    val engine = engineOn: asked =>
      val whole = inMemory(Vector(faithful(1000)))
      val failing: Iterator[Either[ExportFailure, Vector[PositionedRun]]] =
        whole.rowGroups.take(1) ++ Iterator(Left(ExportFailure.Transport("java.net.SocketTimeoutException")))
      Right(if asked == broken then whole.copy(rowGroups = failing) else whole)

    val failed = engine.replay(attempt("2026120109"))
    val next = engine.replay(attempt("2026120110"))

    assertEquals(failed.frames.last, FromEngine.HourFailed(attempt("2026120109"), HourFailure.BucketUnreachable))
    assert(HourFailure.BucketUnreachable.retryable)
    assertEquals(next.done.counts, allMatch(1000))

  test("a reader that dies halts the JVM, so its hour cannot hang"):
    val engine = engineOn(_ => throw new IllegalStateException("the reader died"))

    engine.start(attempt("2026120109"))

    assertEquals(awaitHalt(engine), List(EngineThreads.Failed))

  test("of two hours in flight, the one started first is done first"):
    val engine = EngineHarness(
      lanes = 4,
      Map(hour("2026120109") -> Vector(faithful(3000)), hour("2026120110") -> Vector(faithful(300)))
    )
    engine.start(attempt("2026120109"))
    engine.start(attempt("2026120110"))

    val frames = engine.framesUntil(ends(attempt("2026120110")))

    val done = frames.collect { case done: FromEngine.HourDone => (done.attempt.hour.text, done.counts.runs) }
    assertEquals(done, List(("2026120109", 3000L), ("2026120110", 300L)))

  test("after a cancelled hour is acknowledged nothing follows for it, and the hour started again is whole"):
    val opened = new AtomicInteger
    val firstRowGroupRead = new CountDownLatch(1)
    val never = new CountDownLatch(1)
    val runs = faithful(600) ++ mismatches(600)
    val engine = engineOn: _ =>
      val whole = inMemory(Vector(runs))
      // The first attempt's reader gets one row group and then waits, as it would for a slow bucket.
      val stalling = whole.rowGroups.take(1) ++ Iterator.continually:
        firstRowGroupRead.countDown()
        never.await(1, TimeUnit.MINUTES)
        Left(ExportFailure.Transport("java.net.SocketTimeoutException"))
      Right(if opened.incrementAndGet() == 1 then whole.copy(rowGroups = stalling) else whole)
    val cancelled = attempt("2026120109", number = 1)
    val again = attempt("2026120109", number = 2)

    engine.start(cancelled)
    assert(firstRowGroupRead.await(30, TimeUnit.SECONDS))
    engine.cancel(cancelled)
    engine.start(again)
    val frames = engine.framesUntil(ends(again))

    val afterCancel = frames.dropWhile(_ != FromEngine.HourCancelled(cancelled)).drop(1)
    assert(frames.contains(FromEngine.HourCancelled(cancelled)))
    assertEquals(afterCancel.filter(attemptOf(_).contains(cancelled)), Nil)
    val done = afterCancel.collectFirst { case done: FromEngine.HourDone => done }.get
    assertEquals(done.attempt, again)
    assertEquals(done.counts.matched, 600L)
    assertEquals(done.counts.mismatch, 600L)
    assertEquals(
      afterCancel.collect { case FromEngine.NonMatchRuns(_, kept) => kept }.flatten.map(_.position.row),
      (600L until 1200L).toList
    )

  test("cancelling an hour the engine does not hold is acknowledged all the same"):
    val engine = EngineHarness(lanes = 1, Map.empty)

    engine.cancel(attempt("2026120109"))

    assertEquals(engine.framesUntil(ends(attempt("2026120109"))), List(FromEngine.HourCancelled(attempt("2026120109"))))

  test("cancelling an hour that is already done is acknowledged all the same"):
    val engine = EngineHarness(lanes = 1, Map(hour("2026120109") -> Vector(faithful(5))))
    val _ = engine.replay(attempt("2026120109"))

    engine.cancel(attempt("2026120109"))

    assertEquals(engine.framesUntil(ends(attempt("2026120109"))), List(FromEngine.HourCancelled(attempt("2026120109"))))

  test("Shutdown ends the JVM"):
    val engine = EngineHarness(lanes = 1, Map.empty)

    engine.shutdown()

    assertEquals(engine.halted, List(Engine.Stopped))
