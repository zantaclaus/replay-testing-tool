package replay.imagebuild

import io.circe.syntax.*
import replay.domain.{ImageHandler, ImageManifest}
import replay.engine.image.Describe

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, LinkOption, Path}
import java.time.Instant
import scala.jdk.CollectionConverters.*
import scala.jdk.StreamConverters.*
import scala.util.Using

/** Turns a handler build into an image. */
object ImageBuild:

  /** The image, with its files written into `folder`. */
  def image(build: HandlerBuild, builtAt: Instant, folder: Path): Either[BuildFailure, BuiltImage] =
    manifest(build, builtAt).map: manifest =>
      val manifestFile = Files.write(folder.resolve(ImageManifest.fileName), manifest.asJson.noSpaces.getBytes(UTF_8))
      val layers = List(
        Layer.write(folder.resolve("manifest.tar.gz"), Map(ImageManifest.fileName -> manifestFile)),
        Layer.write(folder.resolve("sources.tar.gz"), sources(build)),
        Layer.write(folder.resolve("jars.tar.gz"), jars(build))
      )
      val config = Blob.write(folder.resolve("config.json"), bytes(OciImage.config(builtAt, layers)))
      BuiltImage(manifest, layers, config, bytes(OciImage.manifest(config, layers)))

  /** What the first layer will say, once the adapters on the class path are found to be in order.
    *
    * The adapters are described in this JVM. The engine loads them in the class loader a replay uses, which shows them
    * the contract and the JDK and nothing of this command's own class path. Their code can still read the environment,
    * the registry's password in it: a build that runs code it does not trust needs a user who can push only there.
    */
  def manifest(build: HandlerBuild, builtAt: Instant): Either[BuildFailure, ImageManifest] =
    for
      _ <- build.problem.map(BuildFailure.UnusableInput(_)).toLeft(())
      described = Describe.classPath(build.describedClassPath)
      _ <- Either.cond(described.failures.isEmpty, (), BuildFailure.FaultyAdapters(described.failures))
      (classPath, testJars) = build.imageJars.map(_.path).splitAt(build.replayClassPath.size)
    yield ImageManifest(
      build.commit,
      builtAt,
      described.adapterApi,
      described.handlers.map(handler => ImageHandler(handler.description.handler, handler.adapter)),
      classPath,
      testJars,
      sourceRoots = build.sourceRoots.map(_.name)
    )

  private def jars(build: HandlerBuild): Map[String, Path] =
    build.imageJars.map(jar => s"${ImageManifest.jarsFolder}/${jar.path}" -> jar.file).toMap

  /** Every file under the source roots. A link is left out: what it points at may lie outside the sources. */
  private def sources(build: HandlerBuild): Map[String, Path] =
    build.sourceRoots
      .flatMap: root =>
        Using.resource(Files.walk(root.folder)):
          _.toScala(List)
            .filter(Files.isRegularFile(_, LinkOption.NOFOLLOW_LINKS))
            .map: file =>
              val underRoot = root.folder.relativize(file).iterator.asScala.mkString("/")
              s"${ImageManifest.sourcesFolder}/${root.name}/$underRoot" -> file
      .toMap

  private def bytes(document: io.circe.Json): Array[Byte] = document.noSpaces.getBytes(UTF_8)
