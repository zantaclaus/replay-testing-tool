package replay.tool.speedtest

import cats.effect.{IO, Ref}

import scala.concurrent.duration.FiniteDuration

/** Adds up how long each step of one speed test took. */
private[speedtest] final class StepClock private (spent: Ref[IO, Vector[(SpeedTestStep, FiniteDuration)]]):

  /** Times `work` and, when it succeeds, adds the time to what `step` took so far. A step that runs for several files
    * at once therefore takes the sum of their times, which can be more than the test took on the wall clock.
    */
  def time[A](step: SpeedTestStep)(work: IO[Either[SpeedTestFailure, A]]): IO[Either[SpeedTestFailure, A]] =
    work.timed.flatMap:
      case (took, done @ Right(_)) => spent.update(StepClock.add(step, took)).as(done)
      case (_, failed) => IO.pure(failed)

private[speedtest] object StepClock:

  def measure(read: StepClock => IO[Either[SpeedTestFailure, RunCount]]): IO[Measurement] =
    for
      spent <- Ref.of[IO, Vector[(SpeedTestStep, FiniteDuration)]](Vector.empty)
      counted <- read(new StepClock(spent))
      steps <- spent.get
    yield Measurement(steps.toList.map((step, took) => StepTiming(step, took.toMillis)), counted)

  private def add(step: SpeedTestStep, took: FiniteDuration)(
      spent: Vector[(SpeedTestStep, FiniteDuration)]
  ): Vector[(SpeedTestStep, FiniteDuration)] =
    spent.indexWhere((timed, _) => timed == step) match
      case -1 => spent :+ (step -> took)
      case at => spent.updated(at, step -> (spent(at)._2 + took))
