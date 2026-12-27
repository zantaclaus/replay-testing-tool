package replay.engine

import io.circe.Json
import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.{Hour, VerdictCounts}
import replay.engine.fixture.EngineHarness.{attempt, attemptOf, ends, inMemory}
import replay.engine.fixture.{EngineHarness, Runs}
import replay.engine.hour.{HourInFlight, HourRuns}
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

  /** Does not return before its time limit. */
  private val hanging: RecordedRun =
    Runs.faithful("hanging").copy(input = Runs.input(Nil, Json.obj(), ending = "hang"))

  private def allMatch(runs: Long): VerdictCounts =
    VerdictCounts(matched = runs, expectedMismatch = 0, mismatch = 0, couldNotReplay = 0, replayErrors = 0)

  private def engineOn(source: Hour => Either[ExportFailure, HourRuns], lanes: Int = 2): EngineHarness =
    new EngineHarness(lanes, source, () => None)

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

  test("progress is reported again and again while a run is being replayed, so an hour of slow runs shows it is alive"):
    val engine = EngineHarness(lanes = 1, Map(hour("2026120109") -> Vector(faithful(9) :+ hanging)))
    val allButTheLast = FromEngine.Progress(attempt("2026120109"), runsDone = 9, runsTotal = 10)

    engine.start(attempt("2026120109"))
    val _ = engine.framesUntil(_ == allButTheLast)
    val whileTheLastRunHangs = List.fill(2)(engine.framesUntil(_ => true)).flatten

    assertEquals(whileTheLastRunHangs, List.fill(2)(allButTheLast))

  test("an hour says how many runs it has as soon as they are counted, before any of them is read"):
    val mayRead = new CountDownLatch(1)
    val engine = engineOn: _ =>
      val whole = inMemory(Vector(faithful(300)))
      Right(whole.copy(batches = whole.batches.map { batch => mayRead.await(30, TimeUnit.SECONDS); batch }))

    engine.start(attempt("2026120109"))
    val first = engine.framesUntil { case _: FromEngine.Progress => true }
    mayRead.countDown()

    assertEquals(first, List(FromEngine.Progress(attempt("2026120109"), runsDone = 0, runsTotal = 300)))

  test("an hour reports its progress every 5,000 runs replayed, however short a time they take"):
    val engine = EngineHarness(lanes = 2, Map(hour("2026120109") -> Vector(faithful(12_000))))

    val replayed = engine.replay(attempt("2026120109"))

    val byRunsReplayed = replayed.frames.collect:
      case FromEngine.Progress(_, runsDone, 12_000L) if runsDone % HourInFlight.ProgressEveryRuns == 0 => runsDone
    assertEquals(byRunsReplayed.distinct, List(0L, 5000L, 10_000L))

  test("a reader waits for the lanes: while they are busy it reads no further than the full queue and one batch more"):
    val batchesRead = new AtomicInteger
    def counted(runs: HourRuns): HourRuns =
      runs.copy(batches = runs.batches.map { batch => batchesRead.incrementAndGet(); batch })
    val engine =
      engineOn(_ => Right(counted(inMemory(Vector(faithful(1) ++ Vector(hanging) ++ faithful(4998))))), lanes = 1)

    engine.start(attempt("2026120109"), runTimeLimit = 4.seconds)
    val untilTheLaneIsBusy = engine.framesUntil { case FromEngine.Progress(_, runsDone, _) => runsDone == 1 }
    val readWhileBusy = batchesRead.get
    val inTheLane = 1
    val inTheQueue = 2
    val inTheReadersHand = 1
    val frames = engine.framesUntil(ends(attempt("2026120109")))

    // On a slow machine the clock may report the hour more than once before its first run is done.
    assertEquals(
      untilTheLaneIsBusy.distinct,
      List(
        FromEngine.Progress(attempt("2026120109"), runsDone = 0, runsTotal = 5000),
        FromEngine.Progress(attempt("2026120109"), runsDone = 1, runsTotal = 5000)
      )
    )
    assert(readWhileBusy <= inTheLane + inTheQueue + inTheReadersHand, readWhileBusy)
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

  test("an hour with no export fails as no export"):
    val replayed = EngineHarness(lanes = 2, Map.empty).replay(attempt("2026120109"))

    assertEquals(
      replayed.frames,
      List(FromEngine.HourFailed(attempt("2026120109"), HourFailure.NoExport, exception = None))
    )

  test("an hour whose data file cannot be read fails as unreadable export, with the class of what was thrown"):
    val engine = engineOn(_ => Left(ExportFailure.Unreadable("java.lang.RuntimeException")))

    val replayed = engine.replay(attempt("2026120109"))

    assertEquals(
      replayed.frames.last,
      FromEngine.HourFailed(
        attempt("2026120109"),
        HourFailure.UnreadableExport,
        exception = Some("java.lang.RuntimeException")
      )
    )

  test("a read that fails part-way fails the hour as bucket unreachable, and the next hour is replayed"):
    val broken = hour("2026120109")
    val engine = engineOn: asked =>
      val whole = inMemory(Vector(faithful(1000)))
      val failing: Iterator[Either[ExportFailure, Vector[PositionedRun]]] =
        whole.batches.take(1) ++ Iterator(Left(ExportFailure.Transport("java.net.SocketTimeoutException")))
      Right(if asked == broken then whole.copy(batches = failing) else whole)

    val failed = engine.replay(attempt("2026120109"))
    val next = engine.replay(attempt("2026120110"))

    assertEquals(
      failed.frames.last,
      FromEngine.HourFailed(
        attempt("2026120109"),
        HourFailure.BucketUnreachable,
        exception = Some("java.net.SocketTimeoutException")
      )
    )
    assertEquals(next.done.counts, allMatch(1000))

  test("a reader that dies halts the JVM, so its hour cannot hang"):
    val engine = engineOn(_ => throw new IllegalStateException("the reader died"))

    engine.start(attempt("2026120109"))

    assertEquals(engine.awaitHalt(), List(ExitStatus.Failed))

  // One lane, so the order of the two ends is the order the readers handed over in. With more lanes the last batches
  // of the first hour and the first of the second are replayed side by side, and a short second hour can end first.
  test("of two hours in flight, the one started first is handed to the lanes first, and so is done first"):
    val engine = EngineHarness(
      lanes = 1,
      Map(hour("2026120109") -> Vector(faithful(3000)), hour("2026120110") -> Vector(faithful(300)))
    )
    engine.start(attempt("2026120109"))
    engine.start(attempt("2026120110"))

    val frames = engine.framesUntil(ends(attempt("2026120110")))

    val done = frames.collect { case done: FromEngine.HourDone => (done.attempt.hour.text, done.counts.runs) }
    assertEquals(done, List(("2026120109", 3000L), ("2026120110", 300L)))

  test("after a cancelled hour is acknowledged nothing follows for it, and the hour started again is whole"):
    val opened = new AtomicInteger
    val firstBatchRead = new CountDownLatch(1)
    val never = new CountDownLatch(1)
    val runs = faithful(600) ++ mismatches(600)
    val engine = engineOn: _ =>
      val whole = inMemory(Vector(runs))
      // The first attempt's reader gets one batch and then waits, as it would for a slow bucket.
      val stalling = whole.batches.take(1) ++ Iterator.continually:
        firstBatchRead.countDown()
        never.await(1, TimeUnit.MINUTES)
        Left(ExportFailure.Transport("java.net.SocketTimeoutException"))
      Right(if opened.incrementAndGet() == 1 then whole.copy(batches = stalling) else whole)
    val cancelled = attempt("2026120109", number = 1)
    val again = attempt("2026120109", number = 2)

    engine.start(cancelled)
    assert(firstBatchRead.await(30, TimeUnit.SECONDS))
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

  test("of an hour cancelled while one of its runs is replayed and others are queued, no other run is replayed"):
    val cancelled = attempt("2026120109")
    val next = attempt("2026120110")
    val engine = EngineHarness(
      lanes = 1,
      Map(
        cancelled.hour -> Vector(faithful(1) ++ Vector(hanging) ++ faithful(4998)),
        next.hour -> Vector(faithful(5))
      )
    )
    engine.start(cancelled, runTimeLimit = 4.seconds)
    val _ = engine.framesUntil { case FromEngine.Progress(_, runsDone, _) => runsDone == 1 }

    engine.cancel(cancelled)
    val untilAcknowledged = engine.framesUntil(ends(cancelled))
    engine.start(next)
    val afterwards = engine.framesUntil(ends(next))

    val warmUp = 1
    assertEquals(untilAcknowledged.last, FromEngine.HourCancelled(cancelled))
    assertEquals(afterwards.filter(attemptOf(_).contains(cancelled)), Nil)
    assertEquals(afterwards.collect { case done: FromEngine.HourDone => done.counts }, List(allMatch(5)))
    assertEquals(engine.replays.get, warmUp + 1 + 1 + 5)

  private val unreadable = Left(ExportFailure.Unreadable("java.lang.RuntimeException"))

  for (ending, batches) <- List[(String, HourRuns => Iterator[Either[ExportFailure, Vector[PositionedRun]]])](
      ("is done", _.batches),
      ("fails", _.batches.take(1) ++ Iterator(unreadable)),
      ("kills its reader", _.batches.take(1) ++ Iterator.fill(1)(throw new IllegalStateException("the reader died")))
    )
  do
    test(s"the data files of an hour that $ending are closed"):
      val closed = new CountDownLatch(1)
      val engine = engineOn: _ =>
        val whole = inMemory(Vector(faithful(300)))
        Right(whole.copy(batches = batches(whole), close = closed.countDown))

      engine.start(attempt("2026120109"))

      assert(closed.await(10, TimeUnit.SECONDS))

  test("the data files of an hour that is cancelled while it is read are closed"):
    val closed = new CountDownLatch(1)
    val stalled = new CountDownLatch(1)
    val never = new CountDownLatch(1)
    val engine = engineOn: _ =>
      val stalling = Iterator.fill(1):
        stalled.countDown()
        never.await()
        unreadable
      Right(HourRuns(total = 300, stalling, closed.countDown))
    engine.start(attempt("2026120109"))
    assert(stalled.await(30, TimeUnit.SECONDS))

    engine.cancel(attempt("2026120109"))

    assert(closed.await(10, TimeUnit.SECONDS))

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

    assertEquals(engine.halted, List(ExitStatus.Stopped))
