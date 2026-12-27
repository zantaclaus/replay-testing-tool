package replay.tool.coverage

import cats.effect.IO
import cats.syntax.all.*
import doobie.*
import doobie.implicits.*
import doobie.postgres.implicits.*
import replay.domain.Digest
import replay.tool.images.ImageFolder
import replay.tool.report.SourceSkip

import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Files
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
    // Postgres refuses this character in any text, so no kept file has it in its path.
    if path.contains('\u0000') then IO.none
    else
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
      image: ImageFolder,
      paths: List[String]
  ): IO[Map[String, SourceSkip]] =
    paths
      .grouped(Sources.filesAtOnce)
      .toList
      .flatTraverse: some =>
        for
          read <- IO.blocking(some.map(path => path -> keptText(image, path)))
          _ <- store(imageDigest, read.collect { case (path, Right(text)) => SourceText(path, text) })
        yield read.collect { case (path, Left(skip)) => path -> skip }
      .map(_.toMap)

  private def keptText(image: ImageFolder, path: String): Either[SourceSkip, String] =
    val sources = image.sources.toAbsolutePath.normalize
    val found = image.manifest.sourceRoots
      .map(root => sources.resolve(root).resolve(path).normalize)
      // The path comes from the image's class files, so it may point anywhere.
      .filter(file => file.startsWith(sources) && Files.isRegularFile(file, NOFOLLOW_LINKS))
    found match
      case Nil => Left(SourceSkip.NotUnderSources)
      case file :: others if others.exists(Files.mismatch(file, _) >= 0) => Left(SourceSkip.SeveralFiles)
      case file :: _ =>
        SourceCheck.keptText(Using.resource(Files.newInputStream(file))(_.readNBytes(SourceCheck.maxBytes + 1)))

  private def store(imageDigest: Digest, files: List[SourceText]): IO[Unit] =
    Update[(Digest, String, String)](
      """INSERT INTO image_source (image_digest, path, source) VALUES (?, ?, ?)
         ON CONFLICT (image_digest, path) DO NOTHING"""
    ).updateMany(files.map(file => (imageDigest, file.path, file.text))).transact(transactor).void

object Sources:

  /** How many files are read and stored together. The text of a file is 512 KB at most. */
  private val filesAtOnce = 50
