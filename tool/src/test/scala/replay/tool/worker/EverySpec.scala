package replay.tool.worker

import cats.effect.IO
import munit.CatsEffectSuite

import scala.concurrent.duration.DurationInt

class EverySpec extends CatsEffectSuite:

  test("a step that takes most of the interval still begins once every interval, not once every interval and a step"):
    val interval = 200.millis
    val stepTakes = 150.millis
    val steps = 4

    for
      begun <- IO.ref(Vector.empty[scala.concurrent.duration.FiniteDuration])
      step = IO.monotonic.flatMap(now => begun.update(_ :+ now)) *> IO.sleep(stepTakes)
      _ <- Worker.every(interval)(step).background.surround(begun.get.iterateUntil(_.size >= steps))
      times <- begun.get
    yield
      val took = times(steps - 1) - times.head
      assert(took >= interval * (steps - 1L), took)
      assert(took < (interval + stepTakes) * (steps - 1L), took)

  test("after a step that overran the interval, the next begins at once"):
    val interval = 50.millis
    val stepTakes = 200.millis

    for
      begun <- IO.ref(Vector.empty[scala.concurrent.duration.FiniteDuration])
      step = IO.monotonic.flatMap(now => begun.update(_ :+ now)) *> IO.sleep(stepTakes)
      _ <- Worker.every(interval)(step).background.surround(begun.get.iterateUntil(_.size >= 2))
      times <- begun.get
    yield assert(times(1) - times.head < stepTakes + interval, times)
