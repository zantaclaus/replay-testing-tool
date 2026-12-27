package replay.tool.worker

import cats.effect.{IO, Ref}
import cats.syntax.all.*

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** Whether the loops an instance's leases depend on still turn. `/liveness` answers from it.
  *
  * A loop turns whether its step succeeds or fails, so a database that is down stops none. Every step ends by a timeout
  * of its own long before [[Pulse.Limit]]: a loop that has not turned for that long is stuck for good, and only a new
  * process helps. The loop that claims is not watched, because pulling an image takes as long as it takes.
  */
final class Pulse private (turned: Ref[IO, Map[String, FiniteDuration]]):

  /** Marks the end of a step of the loop. A loop is watched from its first. */
  def turn(loop: String): IO[Unit] = IO.monotonic.flatMap(now => turned.update(_.updated(loop, now)))

  val isBeating: IO[Boolean] =
    (IO.monotonic, turned.get).mapN((now, turned) => turned.values.forall(now - _ < Pulse.Limit))

object Pulse:

  private[worker] val Limit: FiniteDuration = 10.minutes

  val create: IO[Pulse] = IO.ref(Map.empty[String, FiniteDuration]).map(new Pulse(_))
