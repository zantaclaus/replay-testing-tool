package replay.tool.worker

import cats.effect.IO
import cats.effect.testkit.TestControl
import munit.CatsEffectSuite

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** On a clock that only the program moves, so the times are exact. */
class EverySpec extends CatsEffectSuite:

  /** When each step began in the time watched, counted from the first. */
  private def beginnings(
      interval: FiniteDuration,
      stepTakes: FiniteDuration,
      watched: FiniteDuration
  ): IO[Vector[FiniteDuration]] =
    TestControl.executeEmbed:
      for
        begun <- IO.ref(Vector.empty[FiniteDuration])
        step = IO.monotonic.flatMap(now => begun.update(_ :+ now)) *> IO.sleep(stepTakes)
        _ <- Worker.every(interval)(step).background.surround(IO.sleep(watched))
        times <- begun.get
      yield times.map(_ - times.head)

  test("a step that takes most of the interval still begins once every interval, not once every interval and a step"):
    assertIO(
      beginnings(interval = 200.millis, stepTakes = 150.millis, watched = 700.millis),
      Vector(0.millis, 200.millis, 400.millis, 600.millis)
    )

  test("after a step that overran the interval, the next begins at once"):
    assertIO(
      beginnings(interval = 50.millis, stepTakes = 200.millis, watched = 500.millis),
      Vector(0.millis, 200.millis, 400.millis)
    )
