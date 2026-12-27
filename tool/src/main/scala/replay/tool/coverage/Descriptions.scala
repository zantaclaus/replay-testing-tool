package replay.tool.coverage

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import io.circe.parser.decode
import io.circe.syntax.*
import replay.domain.{Description, Digest}
import replay.tool.images.ImagePin
import replay.tool.settings.ReplaySettings
import replay.tool.vocabulary.ReportWarning

import java.nio.file.Path

/** What the adapters of images say about themselves. An image never changes, so its code is asked once per handler and
  * the answer is kept for every instance.
  *
  * @param unpacked
  *   the folder of an image, held in the image cache while in use
  */
final class Descriptions(
    transactor: Transactor[IO],
    settings: ReplaySettings,
    unpacked: ImagePin => Resource[IO, Path]
):

  /** @return
    *   the warning of the report when the image's code gave no description. Failing to get the image is not that: it
    *   fails the effect
    */
  def of(pin: ImagePin, handler: String): IO[Either[ReportWarning, Description]] =
    kept(pin.digest, handler).flatMap:
      case Some(description) => IO.pure(Right(description))
      case None =>
        unpacked(pin)
          .use(DescribeJvm.describe(settings)(_, handler))
          .flatMap(_.traverse(description => keep(pin.digest, handler, description).as(description)))
          .map(_.toRight(ReportWarning.DescribeFailed))

  /** The description of a handler of an image, when the image's code was asked before and answered. */
  def kept(imageDigest: Digest, handler: String): IO[Option[Description]] =
    sql"""SELECT description::text FROM handler_description
          WHERE image_digest = $imageDigest AND handler = $handler"""
      .query[String]
      .option
      .transact(transactor)
      .flatMap(_.traverse(text => IO.fromEither(decode[Description](text))))

  private def keep(imageDigest: Digest, handler: String, description: Description): IO[Unit] =
    sql"""INSERT INTO handler_description (image_digest, handler, description)
          VALUES ($imageDigest, $handler, ${description.asJson.noSpaces}::jsonb)
          ON CONFLICT (image_digest, handler) DO NOTHING""".update.run.transact(transactor).void
