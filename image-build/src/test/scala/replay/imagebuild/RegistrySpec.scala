package replay.imagebuild

import com.dimafeng.testcontainers.GenericContainer
import com.dimafeng.testcontainers.munit.TestContainerForAll
import io.circe.parser.decode
import munit.FunSuite
import org.testcontainers.containers.wait.strategy.Wait
import replay.domain.{ImageHandler, ImageManifest}
import replay.imagebuild.Fixtures.*

import java.io.File
import java.net.URI
import java.nio.file.{Files, Path}
import java.time.Duration

class RegistrySpec extends FunSuite with TestContainerForAll:

  override val containerDef: GenericContainer.Def[GenericContainer] =
    GenericContainer.Def("registry:2", exposedPorts = Seq(5000), waitStrategy = Wait.forHttp("/v2/"))

  private def urlOf(registry: GenericContainer): URI =
    URI.create(s"http://${registry.host}:${registry.mappedPort(5000)}")

  /** A repository of its own for each test, in the one registry. */
  private def withRepository[A](name: String)(test: (Registry, RegistryReader) => A): A =
    withContainers: container =>
      val url = urlOf(container)
      test(new Registry(url, name, None, Duration.ofSeconds(5), Duration.ofSeconds(30)), new RegistryReader(url, name))

  private def ordersImage(classPath: List[Path] = List(ordersJar())): BuiltImage =
    val sources = sourceRoot("orders/src/main/scala", "orders/Orders.scala" -> "object Orders")
    ImageBuild.image(build(classPath, sourceRoots = List(sources)), BuiltAt, newFolder()).toOption.get

  test("a pushed image is listed under every tag it was pushed with"):
    withRepository("replay/listed"): (registry, reader) =>
      val pushed = registry.push(ordersImage(), List(commit.text, "PR-7"))

      assertEquals(pushed, Right(()))
      assertEquals(reader.tags.sorted, List(commit.text, "PR-7").sorted)

  test("every tag serves the same OCI manifest, under the digest the build computed"):
    withRepository("replay/tagged"): (registry, reader) =>
      val image = ordersImage()

      registry.push(image, List(commit.text, "PR-7"))

      for tag <- List(commit.text, "PR-7") do
        val served = reader.manifest(tag)
        assertEquals(served.digest, image.digest.text)
        assertEquals(served.mediaType, "application/vnd.oci.image.manifest.v1+json")
        assertEquals(served.bytes.toList, image.ociManifest.toList)

  test("the first layer read back from the registry holds the image's manifest and nothing else"):
    withRepository("replay/first-layer"): (registry, reader) =>
      val image = ordersImage()
      registry.push(image, List(commit.text))

      val firstLayer = reader.blob(reader.manifest(commit.text).layerDigests.head)

      val List(only) = entriesOf(firstLayer): @unchecked
      assertEquals(only.name, "manifest.json")
      assertEquals(decode[ImageManifest](only.text), Right(image.manifest))

  test("the sources and jars layers read back from the registry are the bytes that were built"):
    withRepository("replay/other-layers"): (registry, reader) =>
      val image = ordersImage()
      registry.push(image, List(commit.text))

      val List(_, sources, jars) = reader.manifest(commit.text).layerDigests.map(reader.blob): @unchecked

      assertEquals(entriesOf(sources).map(_.name), List("sources/orders/src/main/scala/orders/Orders.scala"))
      assertEquals(jars.toList, Files.readAllBytes(image.layers(2).blob.file).toList)

  test("pushing an image the registry already holds succeeds and moves nothing"):
    withRepository("replay/again"): (registry, reader) =>
      val image = ordersImage()
      registry.push(image, List(commit.text))

      val again = registry.push(image, List(commit.text))

      assertEquals(again, Right(()))
      assertEquals(reader.manifest(commit.text).digest, image.digest.text)

  test("a pull request tag moves to the image pushed last, and the earlier commit keeps its own"):
    withRepository("replay/moved"): (registry, reader) =>
      val (earlier, later) = (ordersImage(), ordersImage(List(ordersJar(), jar("json.jar"))))
      val laterCommit = commit.text.reverse

      registry.push(earlier, List(commit.text, "PR-7"))
      registry.push(later, List(laterCommit, "PR-7"))

      assertEquals(reader.manifest("PR-7").digest, later.digest.text)
      assertEquals(reader.manifest(commit.text).digest, earlier.digest.text)

  test("the command line builds an image from jars and sources and pushes it under the commit and PR-<n>"):
    withContainers: container =>
      val tests = jar("orders-tests.jar")
      val status = Main.run(
        arguments(
          "--commit" -> commit.text,
          "--class-path" -> List(ordersJar(), contractJar(version = 1), tests).mkString(File.pathSeparator),
          "--test-jar" -> tests.toString,
          "--source-root" -> "src/main/scala",
          "--registry" -> urlOf(container).toString,
          "--repository" -> "replay/command-line",
          "--pull-request" -> "128",
          "--built-at" -> BuiltAt.toString
        ),
        environment = Map.empty
      )

      val reader = new RegistryReader(urlOf(container), "replay/command-line")
      val List(only) = entriesOf(reader.blob(reader.manifest("PR-128").layerDigests.head)): @unchecked
      assertEquals(status, Main.Pushed)
      assertEquals(reader.tags.sorted, List(commit.text, "PR-128").sorted)
      assertEquals(
        decode[ImageManifest](only.text),
        Right(
          ImageManifest(
            commit,
            BuiltAt,
            adapterApi = 1,
            handlers = List(ImageHandler("orders", "orders.OrdersReplay")),
            classPath = List("fixture-handler.jar"),
            testJars = List("orders-tests.jar"),
            sourceRoots = List("src/main/scala")
          )
        )
      )

  test("the command line pushes nothing and fails when an adapter is faulty"):
    withContainers: container =>
      val faulty = handlerJar(adapter("orders.OrdersReplay", "orders", declared = "final class"))

      val status = Main.run(
        arguments(
          "--commit" -> commit.text,
          "--class-path" -> List(faulty, contractJar(version = 1)).mkString(File.pathSeparator),
          "--registry" -> urlOf(container).toString,
          "--repository" -> "replay/faulty"
        ),
        environment = Map.empty
      )

      assertEquals(status, Main.Failed)
      assert(!new RegistryReader(urlOf(container), "replay/faulty").holdsRepository)
