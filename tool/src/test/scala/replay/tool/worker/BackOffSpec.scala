package replay.tool.worker

import munit.FunSuite
import replay.protocol.HourFailure
import replay.tool.settings.QueueSettings.MostPauses
import replay.tool.supervisor.HourOutcome.{Cancelled, Failed, JvmLost, NotStarted}
import replay.tool.supervisor.{HourOutcome, JvmLoss}

import scala.concurrent.duration.DurationInt

class BackOffSpec extends FunSuite:

  private val pause = 30.seconds
  private val now = 1.hour

  private val once = BackOff.none.longer(now, pause)

  private def afterThree(outcome: HourOutcome, begun: Boolean): Int =
    BackOff(inARow = 3, until = None).after(outcome, begun, now, pause).inARow

  test("an instance that has just started does not back off"):
    assert(!BackOff.none.isOn(now))

  test("an instance backs off for one pause after an attempt that got nothing replayed, and then no longer"):
    assertEquals((once.isOn(now), once.isOn(now + pause)), (true, false))

  test("each such attempt in a row makes the wait a pause longer, up to a limit"):
    val waits = List
      .iterate((BackOff.none, now), MostPauses + 3): (before, at) =>
        val after = before.longer(at, pause)
        (after, after.until.get)
      .map(_._2)

    assertEquals(
      waits.zip(waits.tail).map((from, until) => (until - from) / pause),
      List.tabulate(MostPauses + 2)(count => (count + 1).min(MostPauses).toDouble)
    )

  test("an attempt that was in flight beside the one that began the wait does not make it longer"):
    assertEquals(once.longer(now + 1.second, pause), once)

  test("a bucket that did not answer, no replay JVM, and one lost before the hour began make an instance back off"):
    val outcomes = List(
      Failed(HourFailure.BucketUnreachable, exception = None),
      NotStarted(JvmLoss.Exited(1)),
      JvmLost(JvmLoss.Exited(137))
    )

    assertEquals(outcomes.map(afterThree(_, begun = false)), List(4, 4, 4))

  test("an attempt that got as far as replaying ends the back-off, however it ended"):
    val replayed =
      List(FakeJvms.replayed, Failed(HourFailure.NoExport, exception = None), JvmLost(JvmLoss.Stalled))
        .map(afterThree(_, begun = true))

    assertEquals(replayed, List(0, 0, 0))

  test("a cancelled attempt says nothing about the instance"):
    assertEquals(afterThree(Cancelled, begun = false), 3)
