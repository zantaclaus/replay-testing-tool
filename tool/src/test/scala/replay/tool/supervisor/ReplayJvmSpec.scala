package replay.tool.supervisor

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import munit.CatsEffectSuite
import replay.domain.Fixtures.hour
import replay.protocol.{AttemptId, StartFailure}
import replay.tool.Eventually.eventuallySeen
import replay.tool.TestSettings
import replay.tool.settings.ReplaySettings
import replay.tool.supervisor.FakeScript.*
import replay.tool.supervisor.HourOutcome.*

import java.util.UUID
import scala.concurrent.duration.{Duration, DurationInt}

/** The supervisor against a scripted engine in a real child JVM: what a process, its socket and its death do. What the
  * two say to each other is in [[EngineClientSpec]]. Every test must end within its deadline and leave no child process
  * behind.
  */
class ReplayJvmSpec extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 1.minute

  private val settings =
    TestSettings.replay.copy(readyDeadline = 20.seconds, stopDeadline = 2.seconds)

  private val replay = UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01")
  private val nine = AttemptId(replay, hour("2026120109"), number = 1)
  private val ten = AttemptId(replay, hour("2026120110"), number = 1)

  private def start(jvm: ReplayJvm, attempt: AttemptId): IO[HourAttempt] = jvm.startHour(attempt, 30.seconds, 10_000)

  private def engine(script: FakeScript, settings: ReplaySettings = settings): Resource[IO, ReplayJvm] =
    ReplayJvm.launch(FakeEngine.command(script, _), environment = Map.empty, settings)

  private val liveChildren: IO[Long] = IO(ProcessHandle.current.children.filter(_.isAlive).count)

  private def inTimeAndLeavingNoChild(jvm: Resource[IO, ReplayJvm])(test: ReplayJvm => IO[Unit]): IO[Unit] =
    jvm.use(test).timeout(30.seconds) *> liveChildren.assertEquals(0L)

  private def withEngine(script: FakeScript)(test: ReplayJvm => IO[Unit]): IO[Unit] =
    inTimeAndLeavingNoChild(engine(script))(test)

  private def outcomeOf(jvm: ReplayJvm, attempt: AttemptId): IO[HourOutcome] =
    start(jvm, attempt).flatMap(_.outcome)

  private def replayed(outcome: HourOutcome): Done = outcome match
    case done: Done => done
    case other => fail(s"the hour was not replayed: $other")

  test("an hour is replayed by a JVM of its own, over its socket"):
    withEngine(Happy): jvm =>
      outcomeOf(jvm, nine).map: outcome =>
        assertEquals(replayed(outcome).nonMatchRuns, ReplayedHour.nonMatchRuns(nine))

  test("a JVM that dies in the middle of an hour is lost, with its exit code"):
    withEngine(Dies): jvm =>
      outcomeOf(jvm, nine).assertEquals(JvmLost(JvmLoss.Exited(1)))

  test("a JVM that does not acknowledge a cancel within the stop deadline is killed, and its other hour is lost"):
    withEngine(IgnoresCancel): jvm =>
      for
        cancelled <- start(jvm, nine)
        other <- start(jvm, ten)
        _ <- jvm.cancel(nine)
        _ <- cancelled.outcome.assertEquals(Cancelled)
        _ <- other.outcome.assertEquals(JvmLost(JvmLoss.CancelNotAcknowledged))
        _ <- eventuallySeen(liveChildren)(_ == 0L)
      yield ()

  test("a JVM that floods stdout and stderr still replays its hour"):
    withEngine(FloodsOutput): jvm =>
      outcomeOf(jvm, nine).map: outcome =>
        assertEquals(replayed(outcome).counts, ReplayedHour.counts)

  test("a JVM asked to shut down exits by itself, well within the stop deadline"):
    val patient = settings.copy(stopDeadline = 20.seconds)

    (engine(Happy, patient).use_.timed.map(_._1) <* liveChildren.assertEquals(0L)).map: took =>
      assert(took < 10.seconds, took)

  test("a JVM that ignores Shutdown is killed after the stop deadline"):
    (engine(GoesSilent).use(start(_, nine)).timed.map(_._1) <* liveChildren.assertEquals(0L))
      .map: took =>
        assert(took >= settings.stopDeadline, took)

  private val agentOption = "includes=com.example.allocation.*,excludes=,output=none"

  test("a JVM that dies before Ready with the agent on is started once more without it"):
    val started = ReplayJvm.orWithoutAgent(Some(agentOption)): agentOption =>
      engine(if agentOption.isDefined then DiesBeforeReady else Happy)

    inTimeAndLeavingNoChild(started): jvm =>
      outcomeOf(jvm, nine).map: outcome =>
        assert(jvm.agentDropped)
        assertEquals(replayed(outcome).counts, ReplayedHour.counts)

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
            assertEquals((ended, starts, jvm.agentDropped), (Some(JvmLost(JvmLoss.Exited(1))), 1, false))

  test("a JVM that fails to start with the agent on, but does not die, is not started again"):
    IO.ref(0)
      .flatMap: starts =>
        val started =
          ReplayJvm.orWithoutAgent(Some(agentOption))(_ => Resource.eval(starts.update(_ + 1)) *> engine(StartFails))
        inTimeAndLeavingNoChild(started): jvm =>
          (jvm.ended, starts.get).mapN: (ended, starts) =>
            assertEquals((ended, starts), (Some(StartFailed(StartFailure.AdapterNotLoaded, fault = None)), 1))
