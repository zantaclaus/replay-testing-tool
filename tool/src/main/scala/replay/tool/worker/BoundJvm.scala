package replay.tool.worker

import cats.effect.{IO, Ref, Resource}
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.tool.images.ImageFailure
import replay.tool.queue.AttemptSteps
import replay.tool.supervisor.HourOutcome.JvmEnded
import replay.tool.worker.BoundJvm.Bound

import java.util.UUID

/** The one replay JVM of this instance, with the image it replays. It is kept from hour to hour of its replay, and goes
  * when the instance binds to another.
  *
  * @param bind
  *   the replay JVM for a replay, or why its image could not be had
  */
private[worker] final class BoundJvm private (
    bind: UUID => Resource[IO, Either[ImageFailure, Binding]],
    current: Ref[IO, Option[Bound]]
):

  private val logger = Slf4jLogger.getLogger[IO]

  /** Why the JVM replays nothing more. None while it can, and when there is no JVM. */
  val ended: IO[Option[JvmEnded]] = current.get.flatMap(_.flatTraverse(_.binding.jvm.ended))

  /** The binding to replay an hour of this replay on, with the steps the hour's attempt took to get it. */
  def to(replay: UUID): IO[Either[ImageFailure, (Binding, AttemptSteps)]] =
    current.get.flatMap:
      case Some(bound) if bound.replay == replay => IO.pure(Right((bound.binding, Binding.runningSteps)))
      case _ =>
        unbind *> IO.uncancelable: poll =>
          poll(bind(replay).allocated).flatMap:
            case (Right(binding), release) =>
              logger.info(
                s"replay $replay: bound, image in ${binding.image.toMillis} ms, " +
                  s"replay JVM in ${binding.jvmStart.toMillis} ms"
              ) *> current.set(Some(Bound(replay, binding, release))).as(Right((binding, binding.startSteps)))
            case (Left(failure), release) => release.as(Left(failure))

  val unbind: IO[Unit] = IO.uncancelable(_ => current.getAndSet(None).flatMap(_.traverse_(_.release)))

private[worker] object BoundJvm:

  private final case class Bound(replay: UUID, binding: Binding, release: IO[Unit])

  def create(bind: UUID => Resource[IO, Either[ImageFailure, Binding]]): IO[BoundJvm] =
    IO.ref(Option.empty[Bound]).map(new BoundJvm(bind, _))
