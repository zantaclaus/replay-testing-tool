package replay.tool

import cats.effect.IO
import cats.syntax.all.*

import scala.concurrent.duration.{DurationInt, FiniteDuration}

object Eventually:

  private val Pause = 20.millis

  /** Looks again, with a pause between two looks, until what it sees holds.
    *
    * @return
    *   what held. A look that never holds fails with the last thing seen, so the test says what was there instead
    */
  def eventuallySeen[A](look: IO[A], within: FiniteDuration = 30.seconds)(holds: A => Boolean): IO[A] =
    def lookUntil(deadline: FiniteDuration): IO[A] =
      (look, IO.monotonic).flatMapN: (seen, now) =>
        if holds(seen) then IO.pure(seen)
        else if now >= deadline then IO.raiseError(AssertionError(s"after $within it was still: $seen"))
        else IO.sleep(Pause) *> lookUntil(deadline)
    IO.monotonic.flatMap(start => lookUntil(start + within))
