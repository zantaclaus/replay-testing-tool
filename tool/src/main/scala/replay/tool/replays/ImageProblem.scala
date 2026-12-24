package replay.tool.replays

import cats.effect.IO
import cats.syntax.all.*
import replay.tool.api.ErrorWord
import replay.tool.images.{Image, ImageFailure, ImageReference}

/** Why an image reference did not lead to an image. A registry that fails is kept apart from an image that is not
  * there, so the first can be tried again and the second cannot.
  */
enum ImageProblem(val error: ErrorWord):
  case InvalidReference extends ImageProblem(ErrorWord.InvalidImageReference)
  case AmbiguousCommit extends ImageProblem(ErrorWord.AmbiguousCommit)
  case UnknownImage extends ImageProblem(ErrorWord.UnknownImage)
  case RegistryFailed extends ImageProblem(ErrorWord.RegistryFailed)

object ImageProblem:

  def of(failure: ImageFailure): ImageProblem = failure match
    case ImageFailure.UnknownImage => UnknownImage
    case ImageFailure.AmbiguousCommit => AmbiguousCommit
    case ImageFailure.RegistryFailed(_) => RegistryFailed

  /** From a reference as it was typed to the image it names now.
    *
    * @param image
    *   the registry's answer to a reference that reads as one
    */
  def resolving(image: ImageReference => IO[Either[ImageFailure, Image]])(
      reference: String
  ): IO[Either[ImageProblem, Image]] =
    ImageReference.parse(reference) match
      case Some(parsed) => image(parsed).map(_.leftMap(of))
      case None => IO.pure(Left(InvalidReference))
