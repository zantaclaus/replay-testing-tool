package replay.tool.replays

import cats.effect.IO
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.tool.images.{Image, ImageFailure, ImageReference}

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** Why an image reference did not lead to an image, as whoever asked is told. A registry that fails is kept apart from
  * an image that is not there or is of another kind, so the first can be tried again and the second cannot.
  */
enum ImageProblem:
  case InvalidReference, AmbiguousCommit, UnknownImage, NotAReplayImage, RegistryFailed

object ImageProblem:

  private val logger = Slf4jLogger.getLogger[IO]

  /** How long a request may wait for the registry, whose timeout holds for one call of the many a request can take. It
    * is shorter than the pages wait for the answer, so nothing is started for a page that has given up.
    */
  private val RequestDeadline: FiniteDuration = 60.seconds

  /** The registry's answer as whoever asked is told it. What went wrong at the registry is told to nobody, so it is
    * logged here, where it is last known: a class name or a status code, nothing the registry sent.
    */
  def answering[A](
      asked: IO[Either[ImageFailure, A]],
      within: FiniteDuration = RequestDeadline
  ): IO[Either[ImageProblem, A]] =
    def failed(why: String) = logger.warn(s"registry failed: $why").as(RegistryFailed)
    asked
      .map(Some(_))
      .timeoutTo(within, IO.none)
      .flatMap:
        case None => failed(s"no answer within ${within.toSeconds} s").map(Left(_))
        case Some(answer) =>
          answer.leftTraverse:
            case ImageFailure.UnknownImage => IO.pure(UnknownImage)
            case ImageFailure.AmbiguousCommit => IO.pure(AmbiguousCommit)
            case ImageFailure.NotAReplayImage => IO.pure(NotAReplayImage)
            case ImageFailure.RegistryFailed(fault) => failed(fault.toString)

  /** From a reference as it was typed to the image it names now.
    *
    * @param image
    *   the registry's answer to a reference that reads as one
    */
  def resolving(image: ImageReference => IO[Either[ImageFailure, Image]])(
      reference: String
  ): IO[Either[ImageProblem, Image]] =
    ImageReference.parse(reference) match
      case Some(parsed) => answering(image(parsed))
      case None => IO.pure(Left(InvalidReference))
