package replay.tool.worker

import cats.effect.IO
import cats.effect.testkit.TestControl
import munit.CatsEffectSuite

import scala.concurrent.duration.DurationInt

/** On a clock that only the program moves, so the times are exact. */
class PulseSpec extends CatsEffectSuite:

  test("an instance whose loops have not begun is alive: it may still be migrating the database"):
    assertIO(Pulse.create.flatMap(_.isBeating), true)

  test("an instance is alive while every loop turned within the limit, and not once one of them did not"):
    val alive = TestControl.executeEmbed:
      for
        pulse <- Pulse.create
        _ <- pulse.turn("reaper") *> pulse.turn("heartbeat")
        _ <- IO.sleep(Pulse.Limit - 1.milli)
        withinTheLimit <- pulse.isBeating
        _ <- pulse.turn("heartbeat") *> IO.sleep(1.milli)
        oneIsStuck <- pulse.isBeating
      yield (withinTheLimit, oneIsStuck)

    assertIO(alive, (true, false))
