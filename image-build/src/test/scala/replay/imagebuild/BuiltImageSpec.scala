package replay.imagebuild

import io.circe.Json
import io.circe.parser.{decode, parse}
import munit.FunSuite
import replay.domain.{Digest, ImageManifest}
import replay.imagebuild.Fixtures.*

import java.nio.file.{Files, Path}
import java.time.Instant

class BuiltImageSpec extends FunSuite:

  private def imageOf(build: HandlerBuild, builtAt: Instant = BuiltAt): BuiltImage =
    ImageBuild
      .image(build, builtAt, newFolder())
      .fold(failure => fail(s"no image was built: ${failure.lines}"), identity)

  private def ordersBuild(): HandlerBuild =
    val tests = jar("orders-tests.jar", "orders/OrdersSpec.class" -> "")
    build(
      classPath = List(ordersJar(), jar("json.jar"), tests),
      testJars = List(tests),
      sourceRoots = List(
        sourceRoot(
          "orders/src/main/scala",
          "orders/Orders.scala" -> "object Orders",
          "orders/Line.scala" -> "class Line"
        ),
        sourceRoot("shared/src/main/scala", "shared/Money.scala" -> "class Money")
      )
    )

  /** What a layer is to a registry, wherever its file was written. */
  private def content(layer: Layer): (Digest, Long, Digest) = (layer.blob.digest, layer.blob.size, layer.diffId)

  private def names(layer: Layer): List[String] = entries(layer.blob.file).map(_.name)

  private def textOf(jar: Path): String = new String(Files.readAllBytes(jar), "UTF-8")

  private def json(bytes: Array[Byte]): Json = parse(new String(bytes, "UTF-8")).toTry.get

  test("the first layer holds manifest.json alone, and it is the image's manifest"):
    val image = imageOf(ordersBuild())

    val List(only) = entries(image.layers(0).blob.file): @unchecked
    assertEquals(only.name, "manifest.json")
    assertEquals(decode[ImageManifest](only.text), Right(image.manifest))

  test("the second layer holds every file of each source root under sources/ and the root's name"):
    val image = imageOf(ordersBuild())

    assertEquals(
      names(image.layers(1)),
      List(
        "sources/orders/src/main/scala/orders/Line.scala",
        "sources/orders/src/main/scala/orders/Orders.scala",
        "sources/shared/src/main/scala/shared/Money.scala"
      )
    )

  test("a file is found in the sources layer at the root the manifest lists, then its package, then its name"):
    val image = imageOf(ordersBuild())

    val root = image.manifest.sourceRoots.head
    val found = entries(image.layers(1).blob.file).find(_.name == s"sources/$root/orders/Orders.scala")
    assertEquals(found.map(_.text), Some("object Orders"))

  test("a link under a source root is left out of the image"):
    val root = sourceRoot("src", "orders/Orders.scala" -> "object Orders")
    val outside = Files.writeString(newFolder().resolve("outside.txt"), "not a source of the handler")
    Files.createSymbolicLink(root.folder.resolve("orders/Linked.scala"), outside)

    val image = imageOf(build(List(ordersJar()), sourceRoots = List(root)))

    assertEquals(names(image.layers(1)), List("sources/src/orders/Orders.scala"))

  test("the third layer holds the class path's jars and the test jars under jars/, without the adapter-api jar"):
    val image = imageOf(ordersBuild())

    assertEquals(names(image.layers(2)), List("jars/fixture-handler.jar", "jars/json.jar", "jars/orders-tests.jar"))

  test("every jar the manifest lists is in the jars layer under that name"):
    val image = imageOf(ordersBuild())

    val listed = (image.manifest.classPath ++ image.manifest.testJars).map(name => s"jars/$name")
    assertEquals(names(image.layers(2)).sorted, listed.sorted)

  test("two jars with one file name are both in the jars layer, each under a path of its own"):
    val (core, otherCore) = (jar("core.jar", "a/Core.class" -> "a"), jar("core.jar", "b/Core.class" -> "b"))

    val image = imageOf(build(List(ordersJar(), core, otherCore)))

    val held = entries(image.layers(2).blob.file).map(entry => entry.name -> entry.text).toMap
    assertEquals(
      held - "jars/fixture-handler.jar",
      Map("jars/core.jar" -> textOf(core), "jars/2/core.jar" -> textOf(otherCore))
    )

  test("the same build at the same time gives the same image digest"):
    val build = ordersBuild()

    assertEquals(imageOf(build).digest, imageOf(build).digest)

  test("another build time changes the manifest layer and the image digest, and leaves sources and jars as they were"):
    val build = ordersBuild()

    val (first, second) = (imageOf(build, BuiltAt), imageOf(build, BuiltAt.plusSeconds(60)))

    assertNotEquals(second.layers(0).blob.digest, first.layers(0).blob.digest)
    assertNotEquals(second.digest, first.digest)
    assertEquals(second.layers.drop(1).map(content), first.layers.drop(1).map(content))

  test("the image manifest is an OCI manifest of the config and the three layers, each by media type, digest and size"):
    val image = imageOf(ordersBuild())

    def descriptor(mediaType: String, blob: Blob) =
      Json.obj(
        "mediaType" -> Json.fromString(mediaType),
        "digest" -> Json.fromString(blob.digest.text),
        "size" -> Json.fromLong(blob.size)
      )
    assertEquals(
      json(image.ociManifest),
      Json.obj(
        "schemaVersion" -> Json.fromInt(2),
        "mediaType" -> Json.fromString("application/vnd.oci.image.manifest.v1+json"),
        "config" -> descriptor("application/vnd.oci.image.config.v1+json", image.config),
        "layers" -> Json.fromValues(
          image.layers.map(layer => descriptor("application/vnd.oci.image.layer.v1.tar+gzip", layer.blob))
        )
      )
    )

  test("the config lists the diff id of each layer in order and says when the image was built"):
    val image = imageOf(ordersBuild())

    val config = json(Files.readAllBytes(image.config.file)).hcursor
    assertEquals(config.downField("rootfs").get[List[Digest]]("diff_ids"), Right(image.layers.map(_.diffId)))
    assertEquals(config.downField("rootfs").get[String]("type"), Right("layers"))
    assertEquals(config.get[String]("created"), Right("2026-12-01T02:00:00Z"))
    assertEquals(config.get[String]("os"), Right("linux"))
    assertEquals(config.get[String]("architecture"), Right("amd64"))

  test("the config's digest and size are those of its bytes"):
    val image = imageOf(ordersBuild())

    val bytes = Files.readAllBytes(image.config.file)
    assertEquals(image.config.digest, Digest.of(bytes))
    assertEquals(image.config.size, bytes.length.toLong)

  test("no file is written when the adapters are faulty"):
    val folder = newFolder()

    val built = ImageBuild.image(build(List(jar("library.jar"))), BuiltAt, folder)

    assertEquals(built.left.map(_.lines), Left(List("no adapter")))
    assertEquals(folder.toFile.list().toList, Nil)
