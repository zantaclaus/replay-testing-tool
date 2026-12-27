package replay.engine.fixture

import io.circe.syntax.*
import replay.adapter.AdapterApi
import replay.domain.Fixtures.commit
import replay.domain.{ImageHandler, ImageManifest}

import java.nio.file.{Files, Path}
import java.time.Instant

/** An unpacked image on disk, as the tool's image cache holds it. */
object ImageFolder:

  def manifest(handlers: List[ImageHandler], adapterApi: Int = AdapterApi.VERSION): ImageManifest =
    ImageManifest(
      commit = commit("4f1c2d3e"),
      builtAt = Instant.parse("2026-12-01T02:00:00Z"),
      adapterApi,
      handlers,
      classPath = List("fixture-handler.jar"),
      testJars = Nil,
      sourceRoots = Nil
    )

  /** An image folder holding the handler jar under the name the manifest lists. */
  def create(folder: Path, handlerJar: Path, manifest: ImageManifest): Path =
    val jars = Files.createDirectories(folder.resolve(ImageManifest.jarsFolder))
    Files.copy(handlerJar, jars.resolve("fixture-handler.jar"))
    Files.writeString(folder.resolve(ImageManifest.fileName), manifest.asJson.noSpaces)
    folder

  /** The image of the echo handler. */
  def echo(folder: Path): Path =
    val jar = EchoHandler.jar(Files.createDirectories(folder.resolve("build")))
    create(
      Files.createDirectories(folder.resolve("image")),
      jar,
      manifest(List(ImageHandler("echo", EchoHandler.AdapterClass)))
    )
