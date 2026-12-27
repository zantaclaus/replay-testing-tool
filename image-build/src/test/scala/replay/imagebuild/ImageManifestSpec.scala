package replay.imagebuild

import munit.FunSuite
import replay.adapter.AdapterApi
import replay.domain.{ImageHandler, ImageManifest}
import replay.imagebuild.Fixtures.*

import java.nio.file.Files

class ImageManifestSpec extends FunSuite:

  private def manifestOf(build: HandlerBuild): ImageManifest =
    ImageBuild.manifest(build, BuiltAt).fold(failure => fail(s"no image was built: ${failure.lines}"), identity)

  private def toFix(build: HandlerBuild): List[String] =
    ImageBuild.manifest(build, BuiltAt).fold(_.lines, manifest => fail(s"an image was built: $manifest"))

  test("the manifest names the commit and the time the image was built at"):
    val manifest = manifestOf(build(List(ordersJar())))

    assertEquals(manifest.commit, commit)
    assertEquals(manifest.builtAt, BuiltAt)

  test("every registered adapter is a handler of the image, by its name and its class"):
    val jar = handlerJar(adapter("orders.OrdersReplay", "orders"), adapter("refunds.RefundsReplay", "refunds"))

    assertEquals(
      manifestOf(build(List(jar))).handlers,
      List(ImageHandler("orders", "orders.OrdersReplay"), ImageHandler("refunds", "refunds.RefundsReplay"))
    )

  test("the class path keeps its order and names each jar by its file name"):
    val (handler, json, text) = (ordersJar(), jar("json.jar"), jar("text.jar"))

    val manifest = manifestOf(build(List(json, handler, text)))

    assertEquals(manifest.classPath, List("json.jar", "fixture-handler.jar", "text.jar"))

  test("a later jar of a file name that is taken is named by its place too, on the class path and among the test jars"):
    val (core, otherCore, tests) = (jar("core.jar"), jar("core.jar"), jar("core.jar"))

    val manifest = manifestOf(build(List(ordersJar(), core, otherCore), testJars = List(tests)))

    assertEquals(manifest.classPath, List("fixture-handler.jar", "core.jar", "2/core.jar"))
    assertEquals(manifest.testJars, List("3/core.jar"))

  test("a test jar is listed as a test jar and never on the class path"):
    val (handler, tests) = (ordersJar(), jar("orders-tests.jar"))

    val manifest = manifestOf(build(List(handler, tests), testJars = List(tests)))

    assertEquals(manifest.classPath, List("fixture-handler.jar"))
    assertEquals(manifest.testJars, List("orders-tests.jar"))

  test("an adapter registered only in a test jar is not a handler of the image"):
    val (handler, tests) = (jar("orders.jar"), ordersJar())

    assertEquals(toFix(build(List(handler, tests), testJars = List(tests))), List("no adapter"))

  test("the adapter-api jar is left off the class path"):
    val manifest = manifestOf(build(List(ordersJar()), contract = List(contractJar(version = 1))))

    assertEquals(manifest.classPath, List("fixture-handler.jar"))

  test("a jar that bundles the contract next to classes of its own stays on the class path"):
    val bundling = jar("bundling.jar", AdapterApi.VERSION_RESOURCE -> "version=1", "library/Thing.class" -> "")

    val manifest = manifestOf(build(List(ordersJar(), bundling), contract = Nil))

    assertEquals(manifest.classPath, List("fixture-handler.jar", "bundling.jar"))

  test("the adapter-api version is the one the contract jar on the class path states"):
    val manifest = manifestOf(build(List(ordersJar()), contract = List(contractJar(version = 7))))

    assertEquals(manifest.adapterApi, 7)

  test("a class path without the contract jar fails the build, beside whatever else there is to fix"):
    val faulty = handlerJar(adapter("orders.OrdersReplay", "orders", declared = "final class"))

    assertEquals(
      toFix(build(List(faulty), contract = Nil)),
      List("no replay-adapter-api jar on the class path", "no public no-argument constructor: orders.OrdersReplay")
    )

  test("the source roots are listed by the names they are kept under"):
    val roots = List(sourceRoot("orders/src/main/scala"), sourceRoot("shared/src/main/scala"))

    val manifest = manifestOf(build(List(ordersJar()), sourceRoots = roots))

    assertEquals(manifest.sourceRoots, List("orders/src/main/scala", "shared/src/main/scala"))

  test("a class path with no registered adapter fails the build with the words no adapter"):
    assertEquals(toFix(build(List(jar("library.jar")))), List("no adapter"))

  test("an adapter that is not a public class fails the build with the fixed words and its class name"):
    val jar = handlerJar(adapter("orders.OrdersReplay", "orders", declared = "final class"))

    assertEquals(toFix(build(List(jar))), List("no public no-argument constructor: orders.OrdersReplay"))

  test("two adapters with one handler name fail the build, each named with its class"):
    val jar = handlerJar(adapter("orders.OrdersReplay", "orders"), adapter("orders.OtherReplay", "orders"))

    assertEquals(
      toFix(build(List(jar))).sorted,
      List("duplicate handler name: orders.OrdersReplay", "duplicate handler name: orders.OtherReplay")
    )

  test("every faulty adapter is reported, not only the first"):
    val jar = handlerJar(
      adapter("orders.OrdersReplay", "orders", declared = "final class"),
      adapter("refunds.RefundsReplay", "refunds", declared = "public abstract class"),
      adapter("returns.ReturnsReplay", "returns")
    )

    assertEquals(
      toFix(build(List(jar))),
      List(
        "no public no-argument constructor: orders.OrdersReplay",
        "adapter threw: refunds.RefundsReplay (java.lang.InstantiationException)"
      )
    )

  test("a class path entry that is not a jar file fails the build and names the file"):
    val folder = newFolder()
    val text = Files.writeString(newFolder().resolve("notes.txt"), "not a jar")

    assertEquals(toFix(build(List(ordersJar(), folder))), List(s"$folder is not a jar file"))
    assertEquals(toFix(build(List(ordersJar(), text))), List(s"$text is not a jar file"))

  test("a source root that is not a folder fails the build and names it"):
    val missing = SourceRoot(newFolder().resolve("src"), "src")

    assertEquals(
      toFix(build(List(ordersJar()), sourceRoots = List(missing))),
      List(s"${missing.folder} is not a folder")
    )
