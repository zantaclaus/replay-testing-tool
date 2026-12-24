package replay.tool.coverage

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.ImageManifest
import replay.tool.images.Digest
import replay.tool.report.SourceSkip

import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.{Files, Path}
import java.util.UUID
import scala.util.Using

/** The source text of measured files, kept per image so the Coverage tab can show a file with its lines. */
final class Sources(transactor: Transactor[IO]):

  /** The kept text of one file of the replay's image.
    *
    * @param path
    *   as the report's coverage names the file
    * @return
    *   none when the file's text was not kept
    */
  def read(replay: UUID, path: String): IO[Option[SourceText]] =
    sql"""SELECT image_source.path, image_source.source
          FROM image_source JOIN replay ON replay.image_digest = image_source.image_digest
          WHERE replay.id = $replay AND image_source.path = $path"""
      .query[(String, String)]
      .map(SourceText.apply)
      .option
      .transact(transactor)

  /** Keeps the text of every file that may be kept. Keeping a file again changes nothing.
    *
    * @param paths
    *   measured files, each a package path and a file name
    * @return
    *   why not, for each file whose text was not kept
    */
  private[coverage] def keep(
      imageDigest: Digest,
      imageFolder: Path,
      sourceRoots: List[String],
      paths: List[String]
  ): IO[Map[String, SourceSkip]] =
    val sources = imageFolder.resolve(ImageManifest.sourcesFolder).toAbsolutePath.normalize
    paths
      .traverse: path =>
        IO.blocking(keptText(sources, sourceRoots, path))
          .flatMap:
            case Right(text) => store(imageDigest, path, text).as(none[(String, SourceSkip)])
            case Left(skip) => IO.pure((path -> skip).some)
      .map(_.flatten.toMap)

  private def keptText(sources: Path, sourceRoots: List[String], path: String): Either[SourceSkip, String] =
    sourceRoots.iterator
      .map(root => sources.resolve(root).resolve(path).normalize)
      // The path comes from the image's class files, so it may point anywhere.
      .find(file => file.startsWith(sources) && Files.isRegularFile(file, NOFOLLOW_LINKS))
      .toRight(SourceSkip.NotUnderSources)
      .map(file => Using.resource(Files.newInputStream(file))(_.readNBytes(SourceCheck.maxBytes + 1)))
      .flatMap(SourceCheck.keptText)

  private def store(imageDigest: Digest, path: String, text: String): IO[Unit] =
    sql"""INSERT INTO image_source (image_digest, path, source) VALUES ($imageDigest, $path, $text)
          ON CONFLICT (image_digest, path) DO NOTHING""".update.run.transact(transactor).void
