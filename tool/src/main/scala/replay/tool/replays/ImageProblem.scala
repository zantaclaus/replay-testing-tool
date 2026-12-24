package replay.tool.replays

import cats.effect.IO
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.tool.images.{Image, ImageFailure, ImageReference}

/** Why an image reference did not lead to an image, as whoever asked is told. A registry that fails is kept apart from
  * an image that is not there, so the first can be tried again and the second cannot.
  */
enum ImageProblem:
  case InvalidReference, AmbiguousCommit, UnknownImage, RegistryFailed

object ImageProblem:

  private val logger = Slf4jLogger.getLogger[IO]

  /** The registry's answer as whoever asked is told it. What went wrong at the registry is told to nobody, so it is
    * logged here, where it is last known: a class name or a status code, nothing the registry sent.
    */
  def answering[A](asked: IO[Either[ImageFailure, A]]): IO[Either[ImageProblem, A]] =
    asked.flatMap(_.leftTraverse:
      case ImageFailure.UnknownImage => IO.pure(UnknownImage)
      case ImageFailure.AmbiguousCommit => IO.pure(AmbiguousCommit)
      case ImageFailure.RegistryFailed(fault) => logger.warn(s"registry failed: $fault").as(RegistryFailed))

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
