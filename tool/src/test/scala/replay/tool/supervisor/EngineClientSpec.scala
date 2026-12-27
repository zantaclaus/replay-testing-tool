package replay.tool.supervisor

import cats.effect.IO
import cats.effect.testkit.TestControl
import cats.syntax.all.*
import munit.CatsEffectSuite
import replay.domain.Fixtures.hour
import replay.domain.Hour
import replay.protocol.*
import replay.tool.supervisor.EngineInMemory.ready
import replay.tool.supervisor.HourOutcome.*
import replay.tool.{CapturedLogs, TestSettings}

import java.nio.ByteBuffer
import java.util.UUID
import scala.concurrent.duration.DurationInt

/** Protocol v1 as the tool speaks it, with an engine the test plays, on a clock that only the program moves. */
class EngineClientSpec extends CatsEffectSuite:

  private val settings = TestSettings.replay
  private val runTimeLimit = 30.seconds
  private val stallLimit = runTimeLimit * 2 + settings.readDeadline

  private val replay = UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01")

  private def attempt(hour: Hour, number: Int = 1) = AttemptId(replay, hour, number)

  private val nine = attempt(hour("2026120109"))
  private val ten = attempt(hour("2026120110"))

  /** Plays `test` with a JVM that did `first` before it was handed out. */
  private def withEngine[A](first: EngineInMemory => IO[Unit] = _.send(ready))(
      test: (ReplayJvm, EngineInMemory) => IO[A]
  ): IO[A] =
    TestControl.executeEmbed(EngineInMemory.start(settings, first).use(test.tupled))

  private def start(jvm: ReplayJvm, attempt: AttemptId): IO[HourAttempt] =
    jvm.startHour(attempt, runTimeLimit, 10_000)

  private def outcomeOf(jvm: ReplayJvm, attempt: AttemptId): IO[HourOutcome] = start(jvm, attempt).flatMap(_.outcome)

  private def progress(attempt: AttemptId, runsDone: Long, runsTotal: Long = 3) =
    FromEngine.Progress(attempt, runsDone, runsTotal)

  private def replayed(outcome: HourOutcome): Done = outcome match
    case done: Done => done
    case other => fail(s"the hour was not replayed: $other")

  private def coverageOf(outcome: HourOutcome): Option[List[Byte]] = replayed(outcome).coverage.map(_.toList)

  test("the tool asks for an hour with the run time limit and the runs to keep"):
    withEngine(): (jvm, engine) =>
      (start(jvm, nine) *> engine.received).assertEquals(ToEngine.StartHour(nine, runTimeLimit, 10_000))

  test("a replayed hour ends with everything the engine sent of it, its runs and coverage data put together in order"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- engine.send(ReplayedHour.frames(nine)*)
        outcome <- hour.outcome
      yield
        // Arrays are equal only to themselves.
        assertEquals(coverageOf(outcome), Some(ReplayedHour.coverage.toList))
        assertEquals(replayed(outcome).copy(coverage = None), ReplayedHour.outcome(nine).copy(coverage = None))

  test("an hour that recorded no coverage has no coverage data"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- engine.send(ReplayedHour.done(nine, coverageChunks = 0))
        outcome <- hour.outcome
      yield assertEquals(coverageOf(outcome), None)

  test("an hour whose coverage data lacks a piece has no coverage data"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- engine.send(
          FromEngine.Coverage(nine, CoverageChunk(ReplayedHour.coverage)),
          ReplayedHour.done(nine, coverageChunks = 2)
        )
        outcome <- hour.outcome
      yield assertEquals(coverageOf(outcome), None)

  test("two hours in flight each end with their own runs, however their frames are mixed"):
    withEngine(): (jvm, engine) =>
      for
        first <- start(jvm, nine)
        second <- start(jvm, ten)
        _ <- engine.send(ReplayedHour.frames(nine).zip(ReplayedHour.frames(ten)).flatMap(_.toList)*)
        outcomes <- (first.outcome, second.outcome).tupled
      yield assertEquals(
        outcomes.toList.map(replayed(_).nonMatchRuns),
        List(nine, ten).map(ReplayedHour.nonMatchRuns)
      )

  /** The clock moves only when nothing else can happen, so after this everything sent has been read. */
  private val everythingSentIsRead = IO.sleep(1.milli)

  test("an hour in flight shows its latest progress"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- engine.send(progress(nine, runsDone = 1), progress(nine, runsDone = 2)) *> everythingSentIsRead
        _ <- hour.progress.assertEquals(Some(AttemptProgress(runsDone = 2, runsTotal = Some(3))))
      yield ()

  test("an hour that has ended shows no progress"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- engine.send(ReplayedHour.frames(nine)*) *> hour.outcome
        _ <- hour.progress.assertEquals(None)
      yield ()

  private def hasMoved(hour: HourAttempt): IO[Boolean] = hour.moved.as(true).timeoutTo(1.second, IO.pure(false))

  test("an hour moves each time the engine says something new of it, and not when it says the same again"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        moved <- List(0, 1, 1, 2).traverse(runsDone => engine.send(progress(nine, runsDone)) *> hasMoved(hour))
      yield assertEquals(moved, List(true, true, false, true))

  test("an hour whose runs the engine has not counted yet shows no total, and has not moved"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- engine.send(progress(nine, runsDone = 0, runsTotal = 0))
        moved <- hasMoved(hour)
        shown <- hour.progress
      yield
        assertEquals(shown, Some(AttemptProgress(runsDone = 0, runsTotal = None)))
        assert(!moved)

  test("an hour the engine fails ends with the engine's word and the class of what was thrown, and the JVM goes on"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        thrown = Some("java.net.ConnectException")
        _ <- engine.send(FromEngine.HourFailed(nine, HourFailure.BucketUnreachable, thrown))
        _ <- hour.outcome.assertEquals(Failed(HourFailure.BucketUnreachable, thrown))
        _ <- jvm.ended.assertEquals(None)
      yield ()

  test("a JVM that speaks protocol version 0 fails its hours, not to be retried, with a message naming both versions"):
    withEngine(_.send(FromEngine.Ready(protocol = 0, adapterApi = 1))): (jvm, _) =>
      val mismatch = ProtocolMismatch(engine = Some(0), tool = 1)
      for
        _ <- jvm.ended.assertEquals(Some(mismatch))
        _ <- outcomeOf(jvm, nine).assertEquals(mismatch)
      yield assertEquals(mismatch.message, "the replay JVM speaks protocol 0, the tool speaks protocol 1")

  private val notAFrame = ByteBuffer.allocate(Framing.LengthBytes + 5).putInt(5).put("hello".getBytes).array
  private val overTheLimit = ByteBuffer.allocate(Framing.LengthBytes).putInt(Protocol.MaxFrameBytes + 1).array

  for (name, first) <- List[(String, EngineInMemory => IO[Unit])](
      "whose first frame is not Ready" -> (_.send(progress(nine, runsDone = 1))),
      "whose first bytes cannot be read" -> (_.sendBytes(notAFrame))
    )
  do
    test(s"a JVM $name speaks an unknown protocol"):
      withEngine(first): (jvm, _) =>
        val mismatch = ProtocolMismatch(engine = None, tool = 1)
        outcomeOf(jvm, nine)
          .assertEquals(mismatch)
          .as(assertEquals(mismatch.message, "the replay JVM speaks protocol unknown, the tool speaks protocol 1"))

  test("a JVM that sends StartFailed fails every hour with its word, and the log says once what is wrong"):
    val fault = DescribeFailure(AdapterFault.AdapterThrew, Some("com.example.Replay"), Some("java.lang.LinkageError"))
    val startFailed = FromEngine.StartFailed(StartFailure.AdapterNotLoaded, Some(fault))
    val outcomes = withEngine(_.send(startFailed))((jvm, _) => List(nine, ten).traverse(outcomeOf(jvm, _)))

    CapturedLogs
      .during(outcomes)
      .map: captured =>
        assertEquals(captured.result, List.fill(2)(StartFailed(StartFailure.AdapterNotLoaded, Some(fault))))
        assertEquals(
          captured.logs.filter(_.contains("cannot replay")),
          List(
            "the replay JVM cannot replay: adapter not loaded: " +
              "adapter threw: com.example.Replay (java.lang.LinkageError)"
          )
        )

  test("a JVM that never sends Ready is lost, and killed"):
    withEngine(_ => IO.unit): (jvm, engine) =>
      for
        _ <- outcomeOf(jvm, nine).assertEquals(NotStarted(JvmLoss.NotReady))
        _ <- engine.killed.assertEquals(true)
      yield ()

  for (name, bytes) <- List("bytes that are not a frame" -> notAFrame, "a frame over the limit" -> overTheLimit) do
    test(s"a JVM that sends $name is lost, and killed"):
      withEngine(): (jvm, engine) =>
        for
          hour <- start(jvm, nine)
          _ <- engine.sendBytes(bytes)
          _ <- hour.outcome.assertEquals(JvmLost(JvmLoss.UnreadableFrame))
          _ <- engine.killed.assertEquals(true)
        yield ()

  test("when the connection takes no more, every hour in flight is lost"):
    TestControl.executeEmbed:
      EngineInMemory
        .start(settings, takesFrames = false)
        .use: (jvm, _) =>
          List(nine, ten).traverse(start(jvm, _)).flatMap(_.traverse(_.outcome))
        .assertEquals(List.fill(2)(JvmLost(JvmLoss.WriteFailed)))

  test("a JVM that goes silent is lost once no hour has moved for two run time limits and the read deadline"):
    withEngine(): (jvm, engine) =>
      for
        hour <- start(jvm, nine)
        _ <- IO.sleep(1.minute) *> engine.send(progress(nine, runsDone = 1))
        lost <- hour.outcome.timed
        (took, outcome) = lost
      yield
        assertEquals(outcome, JvmLost(JvmLoss.Stalled))
        assert(took > stallLimit && took <= stallLimit + settings.readDeadline / 5, took)

  test("an hour that stands still while another hour of its JVM moves is not lost"):
    withEngine(): (jvm, engine) =>
      for
        waiting <- start(jvm, nine)
        moving <- start(jvm, ten)
        _ <- (1L to 5L).toList.traverse_(runsDone =>
          IO.sleep(stallLimit / 2) *> engine.send(progress(ten, runsDone, runsTotal = 5))
        )
        _ <- engine.send((ReplayedHour.frames(nine) ++ ReplayedHour.frames(ten))*)
        outcomes <- (waiting.outcome, moving.outcome).tupled
      yield assertEquals(outcomes.toList.map(replayed(_).counts), List.fill(2)(ReplayedHour.counts))

  test("a cancelled hour ends as cancelled, and the JVM lives on"):
    withEngine(): (jvm, engine) =>
      for
        held <- start(jvm, nine)
        _ <- engine.send(FromEngine.HourCancelled(nine)).delayBy(1.second).start
        _ <- jvm.cancel(nine)
        _ <- held.outcome.assertEquals(Cancelled)
        _ <- jvm.ended.assertEquals(None)
      yield ()

  test("a cancel returns when the engine has said the slot is free, not before"):
    withEngine(): (jvm, engine) =>
      for
        _ <- start(jvm, nine) *> engine.received
        cancelling <- jvm.cancel(nine).timed.start
        _ <- engine.received.assertEquals(ToEngine.CancelHour(nine))
        _ <- IO.sleep(3.seconds) *> engine.send(FromEngine.HourCancelled(nine))
        took <- cancelling.joinWithNever.map(_._1)
      yield assertEquals(took, 3.seconds)

  test("cancelling an hour that is not in flight asks the engine for nothing"):
    withEngine(): (jvm, engine) =>
      for
        ended <- start(jvm, nine) <* engine.received
        _ <- engine.send(ReplayedHour.frames(nine)*) *> ended.outcome
        _ <- jvm.cancel(nine) *> jvm.cancel(ten)
        asked <- engine.received.map(Option(_)).timeoutTo(1.second, IO.none)
      yield assertEquals(asked, None)

  test("an hour cancelled and started again gets none of the frames of its cancelled attempt"):
    val again = nine.copy(number = 2)
    val stale = List(
      ReplayedHour.strayRun(nine),
      FromEngine.Coverage(nine, CoverageChunk(Array[Byte](9)))
    )

    withEngine(): (jvm, engine) =>
      for
        cancelled <- start(jvm, nine)
        _ <- engine.send((stale :+ FromEngine.HourCancelled(nine))*).delayBy(1.second).start
        _ <- jvm.cancel(nine)
        second <- start(jvm, again)
        (firstFrames, lastFrames) = ReplayedHour.frames(again).splitAt(3)
        _ <- engine.send((firstFrames ++ stale ++ List(ReplayedHour.done(nine, coverageChunks = 1)) ++ lastFrames)*)
        outcome <- second.outcome
        _ <- cancelled.outcome.assertEquals(Cancelled)
      yield
        assertEquals(replayed(outcome).nonMatchRuns, ReplayedHour.nonMatchRuns(again))
        assertEquals(coverageOf(outcome), Some(ReplayedHour.coverage.toList))

  test("a JVM that does not acknowledge a cancel within the stop deadline is killed, and its other hour is lost"):
    withEngine(): (jvm, engine) =>
      for
        cancelled <- start(jvm, nine)
        other <- start(jvm, ten)
        took <- jvm.cancel(nine).timed.map(_._1)
        _ <- cancelled.outcome.assertEquals(Cancelled)
        _ <- other.outcome.assertEquals(JvmLost(JvmLoss.CancelNotAcknowledged))
        _ <- engine.killed.assertEquals(true)
      yield assertEquals(took, settings.stopDeadline)

  test("a cancel whose caller gives up still frees the slot or ends the JVM"):
    withEngine(): (jvm, _) =>
      for
        held <- start(jvm, nine)
        other <- start(jvm, ten)
        _ <- jvm.cancel(nine).timeoutTo(100.millis, IO.unit)
        _ <- held.outcome.assertEquals(Cancelled)
        _ <- other.outcome.assertEquals(JvmLost(JvmLoss.CancelNotAcknowledged))
      yield ()

  test("when the JVM dies, every hour in flight is lost with its exit code"):
    withEngine(): (jvm, engine) =>
      for
        first <- start(jvm, nine)
        second <- start(jvm, ten)
        _ <- engine.exits(code = 3)
        outcomes <- (first.outcome, second.outcome).tupled
      yield assertEquals(outcomes.toList, List.fill(2)(JvmLost(JvmLoss.Exited(3))))

  test("an hour started on a JVM that was lost has not started, and had no part in the loss"):
    withEngine(): (jvm, engine) =>
      for
        first <- start(jvm, nine)
        _ <- engine.exits(code = 1) *> first.outcome
        _ <- outcomeOf(jvm, ten).assertEquals(NotStarted(JvmLoss.Exited(1)))
        _ <- jvm.ended.assertEquals(Some(JvmLost(JvmLoss.Exited(1))))
      yield ()

  private val threadFailed = FromEngine.EngineFailed("lane-3", "java.lang.StackOverflowError")

  test(
    "a JVM that says which of its threads failed is lost with its exit code, and the log has the thread and the class"
  ):
    val outcome = withEngine(): (jvm, engine) =>
      start(jvm, nine).flatMap(hour => engine.send(threadFailed) *> engine.exits(code = 1) *> hour.outcome)

    CapturedLogs
      .during(outcome)
      .map: captured =>
        assertEquals(captured.result, JvmLost(JvmLoss.Exited(1)))
        assert(
          captured.logs.exists(_.contains("its thread lane-3 failed: java.lang.StackOverflowError")),
          captured.logs
        )

  test("a JVM that fails before it is ready is lost, and not taken for one that speaks another protocol"):
    withEngine(engine => engine.send(threadFailed) *> engine.exits(code = 1)): (jvm, _) =>
      outcomeOf(jvm, nine).assertEquals(NotStarted(JvmLoss.Exited(1)))

  test("an hour in flight when the tool stops the JVM is lost because the tool stopped it, not because it exited"):
    def exitsWhenAsked(engine: EngineInMemory): IO[Unit] =
      engine.received.iterateUntil(_ == ToEngine.Shutdown) *> engine.exits(code = 0)

    TestControl.executeEmbed:
      EngineInMemory
        .start(settings)
        .use((jvm, engine) => (start(jvm, nine), exitsWhenAsked(engine).start).tupled)
        .flatMap((held, _) => held.outcome)
        .assertEquals(JvmLost(JvmLoss.Stopped))
