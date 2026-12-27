package replay.tool.worker

import cats.effect.IO
import cats.effect.testkit.TestControl
import munit.CatsEffectSuite

import scala.concurrent.duration.DurationInt

/** On a clock that only the program moves, so the times are exact. */
class DatabaseWatchSpec extends CatsEffectSuite:

  private val lease = 30.seconds
  private val failing = IO.raiseError[Unit](IllegalStateException())

  test("an instance judges no lease until it has had the database for a whole lease"):
    val judges = TestControl.executeEmbed:
      for
        watch <- DatabaseWatch.create(lease)
        early <- IO.sleep(lease - 1.milli) *> watch.mayJudgeLeases
        later <- IO.sleep(1.milli) *> watch.mayJudgeLeases
      yield (early, later)

    assertIO(judges, (false, true))

  test("a step that fails makes the instance wait another whole lease"):
    val judges = TestControl.executeEmbed:
      for
        watch <- DatabaseWatch.create(lease)
        _ <- IO.sleep(lease) *> watch.over(failing).attempt
        afterTheFailure <- watch.mayJudgeLeases
        aLeaseLater <- IO.sleep(lease) *> watch.mayJudgeLeases
      yield (afterTheFailure, aLeaseLater)

    assertIO(judges, (false, true))

  test("a step that succeeds changes nothing"):
    val judges = TestControl.executeEmbed:
      DatabaseWatch.create(lease).flatMap(watch => IO.sleep(lease) *> watch.over(IO.unit) *> watch.mayJudgeLeases)

    assertIO(judges, true)
