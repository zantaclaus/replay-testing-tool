package replay.tool.supervisor

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import munit.CatsEffectSuite
import replay.domain.Hour
import replay.protocol.{AttemptId, HourFailure, StartFailure}
import replay.tool.Eventually.eventuallySeen
import replay.tool.TestSettings
import replay.tool.settings.ReplaySettings
import replay.tool.supervisor.FakeScript.*
import replay.tool.supervisor.HourOutcome.*

import java.io.IOException
import java.util.UUID
import scala.concurrent.duration.{Duration, DurationInt, FiniteDuration}

/** The supervisor against a scripted engine in a real child JVM. Every test must end within its deadline and leave no
  * child process behind.
  */
class ReplayJvmSpec extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 1.minute

  private val settings =
    TestSettings.replay.copy(readyDeadline = 20.seconds, readDeadline = 500.millis, stopDeadline = 2.seconds)

  /** The limits of the tests that wait for a JVM to be given up on. */
  private val shortRunTimeLimit = 300.millis
  private val stallLimit = shortRunTimeLimit + settings.readDeadline

  private val replay = UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01")
  private val nine = Hour.parse("2026120109").get
  private val ten = nine.next

  private def attempt(hour: Hour, number: Int = 1) = AttemptId(replay, hour, number)

  private def start(jvm: ReplayJvm, attempt: AttemptId, runTimeLimit: FiniteDuration = 30.seconds): IO[HourAttempt] =
    jvm.startHour(attempt, runTimeLimit, 10_000)

  private def engine(script: FakeScript, settings: ReplaySettings = settings): Resource[IO, ReplayJvm] =
    ReplayJvm.launch(FakeEngine.command(script, _), environment = Map.empty, settings)

  private val liveChildren: IO[Long] = IO(ProcessHandle.current.children.filter(_.isAlive).count)

  private def inTimeAndLeavingNoChild(jvm: Resource[IO, ReplayJvm])(test: ReplayJvm => IO[Unit]): IO[Unit] =
    jvm.use(test).timeout(30.seconds) *> liveChildren.assertEquals(0L)

  private def withEngine(script: FakeScript, settings: ReplaySettings = settings)(
      test: ReplayJvm => IO[Unit]
  ): IO[Unit] =
    inTimeAndLeavingNoChild(engine(script, settings))(test)

  private def outcomeOf(jvm: ReplayJvm, attempt: AttemptId): IO[HourOutcome] =
    start(jvm, attempt).flatMap(_.outcome)

  private def replayed(outcome: HourOutcome): Done = outcome match
    case done: Done => done
    case other => fail(s"the hour was not replayed: $other")

  test("a replayed hour ends with its counts, groups, rule hits and timings"):
    withEngine(Happy): jvm =>
      outcomeOf(jvm, attempt(nine)).map: outcome =>
        val done = replayed(outcome)
        assertEquals(
          (done.counts, done.groups, done.timings),
          (FakeEngine.counts, FakeEngine.groups, FakeEngine.timings)
        )

  test("the non-Match runs of an hour sent in several frames are put together in the order sent"):
    withEngine(Happy): jvm =>
      outcomeOf(jvm, attempt(nine)).map: outcome =>
        assertEquals(replayed(outcome).nonMatchRuns, FakeEngine.nonMatchRuns(attempt(nine)))

  test("the coverage data of an hour sent in several frames is put together"):
    withEngine(Happy): jvm =>
      outcomeOf(jvm, attempt(nine)).map: outcome =>
        assertEquals(replayed(outcome).coverage.map(_.toList), Some(FakeEngine.coverage.toList))

  test("an hour that recorded no coverage has no coverage data"):
    withEngine(WithoutCoverage): jvm =>
      outcomeOf(jvm, attempt(nine)).map(outcome => assertEquals(replayed(outcome).coverage.map(_.toList), None))

  test("two hours in flight each end with their own runs"):
    withEngine(Happy): jvm =>
      for
        first <- start(jvm, attempt(nine))
        second <- start(jvm, attempt(ten))
        outcomes <- (first.outcome, second.outcome).tupled
      yield
        assertEquals(replayed(outcomes._1).nonMatchRuns, FakeEngine.nonMatchRuns(attempt(nine)))
        assertEquals(replayed(outcomes._2).nonMatchRuns, FakeEngine.nonMatchRuns(attempt(ten)))

  test("an hour in flight shows its latest progress"):
    withEngine(HoldsHours): jvm =>
      start(jvm, attempt(nine)).flatMap(hour => eventuallySeen(hour.progress)(_ == Some(FakeEngine.progress))).void

  private def movesWithin(hour: HourAttempt, within: FiniteDuration): IO[Boolean] =
    hour.moved.as(true).timeoutTo(within, IO.pure(false))

  test("an hour has moved as soon as the engine says how many runs it has, long before it ends"):
    withEngine(HoldsHours): jvm =>
      start(jvm, attempt(nine)).flatMap(_.moved)

  test("an hour moves again each time the engine says something new of it"):
    withEngine(MovesSecondHour): jvm =>
      for
        _ <- start(jvm, attempt(nine))
        second <- start(jvm, attempt(ten))
        _ <- second.moved.replicateA_(3).timeout(FakeEngine.secondHourMoves)
      yield ()

  test("an hour of which the engine says nothing new has not moved"):
    withEngine(HoldsHours): jvm =>
      for
        hour <- start(jvm, attempt(nine))
        _ <- hour.moved
        again <- movesWithin(hour, 200.millis)
      yield assert(!again)

  test("an hour whose runs the engine has not counted yet shows no total, and has not moved"):
    withEngine(NotCountedYet): jvm =>
      for
        hour <- start(jvm, attempt(nine))
        _ <- eventuallySeen(hour.progress)(_ == Some(AttemptProgress(runsDone = 0, runsTotal = None)))
        moved <- movesWithin(hour, 200.millis)
      yield assert(!moved)

  test("an hour that has ended shows no progress"):
    withEngine(Happy): jvm =>
      start(jvm, attempt(nine)).flatMap(hour => hour.outcome *> hour.progress).assertEquals(None)

  test("an hour the engine fails ends with the engine's word, and the JVM goes on"):
    withEngine(FailsHours): jvm =>
      for
        _ <- outcomeOf(jvm, attempt(nine)).assertEquals(Failed(HourFailure.NoExport))
        _ <- jvm.ended.assertEquals(None)
      yield ()

  test("a JVM that speaks protocol version 0 fails its hours, not to be retried, with a message naming both versions"):
    withEngine(ProtocolZero): jvm =>
      for
        outcome <- outcomeOf(jvm, attempt(nine))
        _ <- jvm.ended.assertEquals(Some(ProtocolMismatch(engine = Some(0), tool = 1)))
      yield
        assertEquals(outcome, ProtocolMismatch(engine = Some(0), tool = 1))
        assertEquals(
          ProtocolMismatch(engine = Some(0), tool = 1).message,
          "the replay JVM speaks protocol 0, the tool speaks protocol 1"
        )

  test("a JVM whose first frame is not Ready speaks an unknown protocol"):
    withEngine(ProgressFirst): jvm =>
      outcomeOf(jvm, attempt(nine)).assertEquals(ProtocolMismatch(engine = None, tool = 1))

  test("a JVM whose first bytes cannot be read speaks an unknown protocol"):
    withEngine(GarbageFirst): jvm =>
      for outcome <- outcomeOf(jvm, attempt(nine))
      yield
        assertEquals(outcome, ProtocolMismatch(engine = None, tool = 1))
        assertEquals(
          ProtocolMismatch(engine = None, tool = 1).message,
          "the replay JVM speaks protocol unknown, the tool speaks protocol 1"
        )

  test("a JVM that sends StartFailed fails every hour with its word"):
    withEngine(StartFails): jvm =>
      for
        _ <- outcomeOf(jvm, attempt(nine)).assertEquals(StartFailed(StartFailure.AdapterNotLoaded))
        _ <- outcomeOf(jvm, attempt(ten)).assertEquals(StartFailed(StartFailure.AdapterNotLoaded))
      yield ()

  test("a JVM that never sends Ready is lost at the ready deadline"):
    withEngine(NeverReady, settings.copy(readyDeadline = 1.second)): jvm =>
      outcomeOf(jvm, attempt(nine)).assertEquals(JvmLost(JvmLoss.NotReady))

  test("a JVM that sends bytes that are not a frame is lost"):
    withEngine(Garbage): jvm =>
      outcomeOf(jvm, attempt(nine)).assertEquals(JvmLost(JvmLoss.UnreadableFrame))

  test("a JVM that sends a frame over the limit is lost"):
    withEngine(Oversize): jvm =>
      outcomeOf(jvm, attempt(nine)).assertEquals(JvmLost(JvmLoss.UnreadableFrame))

  test("a JVM that goes silent is lost once no hour has moved for the run time limit and the read deadline"):
    withEngine(GoesSilent): jvm =>
      start(jvm, attempt(nine), shortRunTimeLimit)
        .flatMap(_.outcome)
        .timed
        .map: (took, outcome) =>
          assertEquals(outcome, JvmLost(JvmLoss.Stalled))
          assert(took >= stallLimit, took)

  test("an hour that stands still while another hour of its JVM moves is not lost"):
    withEngine(MovesSecondHour): jvm =>
      for
        waiting <- start(jvm, attempt(nine), shortRunTimeLimit)
        moving <- start(jvm, attempt(ten), shortRunTimeLimit)
        outcomes <- (waiting.outcome.timed, moving.outcome).tupled
      yield
        val ((stoodStill, waited), moved) = outcomes
        assert(FakeEngine.secondHourMoves > stallLimit)
        assert(stoodStill > stallLimit, stoodStill)
        assertEquals((replayed(waited).counts, replayed(moved).counts), (FakeEngine.counts, FakeEngine.counts))

  test("a cancel whose caller gives up still frees the slot or ends the JVM"):
    withEngine(IgnoresCancel): jvm =>
      for
        held <- start(jvm, attempt(nine))
        other <- start(jvm, attempt(ten))
        _ <- jvm.cancel(attempt(nine)).timeoutTo(100.millis, IO.unit)
        _ <- held.outcome.assertEquals(Cancelled)
        _ <- other.outcome.assertEquals(JvmLost(JvmLoss.CancelNotAcknowledged))
      yield ()

  test("a JVM that dies in the middle of an hour is lost"):
    withEngine(Dies): jvm =>
      outcomeOf(jvm, attempt(nine)).map(outcome => assert(died(outcome), outcome))

  test("when the JVM dies, both hours in flight are lost"):
    withEngine(DiesWithTwoHours): jvm =>
      for
        first <- start(jvm, attempt(nine))
        second <- start(jvm, attempt(ten))
        outcomes <- (first.outcome, second.outcome).tupled
      yield
        assert(died(outcomes._1), outcomes._1)
        assert(died(outcomes._2), outcomes._2)

  test("an hour started on a JVM that was lost is lost at once"):
    withEngine(Dies): jvm =>
      for
        lost <- outcomeOf(jvm, attempt(nine))
        _ <- outcomeOf(jvm, attempt(ten)).assertEquals(lost)
        _ <- jvm.ended.assertEquals(Some(lost))
      yield ()

  test("when the writer fails, every hour in flight is lost"):
    val failingWrites =
      for
        listening <- EngineSocket.listen
        process <- EngineProcess.start(FakeEngine.command(HoldsHours, listening.path), Map.empty, settings.stopDeadline)
        accept = listening.accept.map(_.copy(write = _ => IO.raiseError(IOException("the socket is gone"))))
        jvm <- ReplayJvm.over(accept, process, settings)
      yield jvm

    inTimeAndLeavingNoChild(failingWrites): jvm =>
      for
        first <- start(jvm, attempt(nine))
        second <- start(jvm, attempt(ten))
        _ <- first.outcome.assertEquals(JvmLost(JvmLoss.WriteFailed))
        _ <- second.outcome.assertEquals(JvmLost(JvmLoss.WriteFailed))
      yield ()

  test("a cancelled hour ends as cancelled, and the JVM lives on"):
    withEngine(HoldsHours): jvm =>
      for
        held <- start(jvm, attempt(nine))
        _ <- jvm.cancel(attempt(nine))
        _ <- held.outcome.assertEquals(Cancelled)
        _ <- jvm.ended.assertEquals(None)
      yield ()

  test("cancelling an hour that is not in flight does nothing"):
    withEngine(Happy): jvm =>
      for
        _ <- outcomeOf(jvm, attempt(nine))
        _ <- jvm.cancel(attempt(nine))
        _ <- jvm.cancel(attempt(ten))
        _ <- jvm.ended.assertEquals(None)
      yield ()

  test("an hour cancelled and started again gets none of the frames of its cancelled attempt"):
    withEngine(LateFrames): jvm =>
      for
        cancelled <- start(jvm, attempt(nine, number = 1))
        _ <- jvm.cancel(attempt(nine, number = 1))
        again <- outcomeOf(jvm, attempt(nine, number = 2))
        _ <- cancelled.outcome.assertEquals(Cancelled)
      yield
        assertEquals(replayed(again).nonMatchRuns, FakeEngine.nonMatchRuns(attempt(nine, number = 2)))
        assertEquals(replayed(again).coverage.map(_.toList), Some(FakeEngine.coverage.toList))

  test("a JVM that does not acknowledge a cancel within the stop deadline is killed, and its other hour is lost"):
    withEngine(IgnoresCancel): jvm =>
      for
        cancelled <- start(jvm, attempt(nine))
        other <- start(jvm, attempt(ten))
        _ <- jvm.cancel(attempt(nine))
        _ <- cancelled.outcome.assertEquals(Cancelled)
        _ <- other.outcome.assertEquals(JvmLost(JvmLoss.CancelNotAcknowledged))
        _ <- eventuallySeen(liveChildren)(_ == 0L)
      yield ()

  test("a JVM that floods stdout and stderr still replays its hour"):
    withEngine(FloodsOutput): jvm =>
      outcomeOf(jvm, attempt(nine)).map: outcome =>
        assertEquals(replayed(outcome).counts, FakeEngine.counts)

  test("a JVM asked to shut down exits by itself, well within the stop deadline"):
    val patient = settings.copy(stopDeadline = 20.seconds)

    (engine(Happy, patient).use_.timed.map(_._1) <* liveChildren.assertEquals(0L)).map: took =>
      assert(took < 10.seconds, took)

  test("a JVM that ignores Shutdown is killed after the stop deadline"):
    (engine(GoesSilent).use(start(_, attempt(nine))).timed.map(_._1) <* liveChildren.assertEquals(0L))
      .map: took =>
        assert(took >= settings.stopDeadline, took)

  test("an hour in flight when the JVM is stopped is lost"):
    engine(HoldsHours)
      .use(start(_, attempt(nine)))
      .flatMap(_.outcome)
      .timeout(30.seconds)
      .map(outcome => assert(died(outcome), outcome))

  private val agentOption = "includes=com.example.allocation.*,excludes=,output=none"

  test("a JVM that dies before Ready with the agent on is started once more without it"):
    val started = ReplayJvm.orWithoutAgent(Some(agentOption)): agentOption =>
      engine(if agentOption.isDefined then DiesBeforeReady else Happy)

    inTimeAndLeavingNoChild(started): jvm =>
      outcomeOf(jvm, attempt(nine)).map: outcome =>
        assert(jvm.agentDropped)
        assertEquals(replayed(outcome).counts, FakeEngine.counts)

  test("a JVM that starts with the agent on keeps it"):
    inTimeAndLeavingNoChild(ReplayJvm.orWithoutAgent(Some(agentOption))(_ => engine(Happy))): jvm =>
      jvm.ended.map(ended => assertEquals((jvm.agentDropped, ended), (false, None)))

  test("a JVM that dies before Ready without the agent is not started again"):
    IO.ref(0)
      .flatMap: starts =>
        val started =
          ReplayJvm.orWithoutAgent(None)(_ => Resource.eval(starts.update(_ + 1)) *> engine(DiesBeforeReady))
        inTimeAndLeavingNoChild(started): jvm =>
          (jvm.ended, starts.get).mapN: (ended, starts) =>
            assertEquals((ended, starts, jvm.agentDropped), (Some(JvmLost(JvmLoss.Exited)), 1, false))

  test("a JVM that fails to start with the agent on, but does not die, is not started again"):
    IO.ref(0)
      .flatMap: starts =>
        val started =
          ReplayJvm.orWithoutAgent(Some(agentOption))(_ => Resource.eval(starts.update(_ + 1)) *> engine(StartFails))
        inTimeAndLeavingNoChild(started): jvm =>
          (jvm.ended, starts.get).mapN: (ended, starts) =>
            assertEquals((ended, starts), (Some(StartFailed(StartFailure.AdapterNotLoaded)), 1))

  private def died(outcome: HourOutcome): Boolean =
    outcome == JvmLost(JvmLoss.Exited) || outcome == JvmLost(JvmLoss.SocketClosed)
