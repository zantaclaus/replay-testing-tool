package replay.tool.coverage

import cats.effect.{IO, Resource}
import fs2.io.file.Files as TemporaryFiles
import io.circe.syntax.*
import replay.domain.Fixtures.commit
import replay.domain.{CoverageScope, ImageHandler, ImageManifest}
import replay.tool.images.ImageFolder

import java.nio.file.{Files, Path}
import java.time.Instant

/** An unpacked image of a tiny handler. Its code under test is one class, `Discount`. Beside it, in the same package
  * and the same jar, sit classes that must never be measured: a `*Spec`, a `*Test` and the adapter, each with a nested
  * class. A class of another package and a test jar complete it.
  *
  * @param classes
  *   the class files the jars were packed from
  */
final case class PricingImage(folder: Path, manifest: ImageManifest, classes: Path):

  /** The execution data of an hour whose one run asked for the discount on `amount`. */
  def hour(amount: Int): Array[Byte] =
    InstrumentedRun.executionData(classes): loader =>
      val _ =
        loader.loadClass("com.example.pricing.Discount").getMethod("of", classOf[Int]).invoke(null, Int.box(amount))

  def imageFolder: ImageFolder = ImageFolder(folder, manifest)

  def discountSource: Path =
    folder.resolve(ImageManifest.sourcesFolder).resolve(PricingImage.sourceRoot).resolve(PricingImage.discount)

object PricingImage:

  val handler = "price-order"
  val adapter = "com.example.pricing.PricingAdapter"
  val scope: CoverageScope = CoverageScope(includes = List("com.example.pricing.*"), excludes = Nil)
  val sourceRoot = "src/main/java"
  val discount = "com/example/pricing/Discount.java"

  /** Lines of code: 7, 8 and 10 in `of`, where 100 or less takes one branch and more takes the other; 14, 15 and 17 in
    * `never`, which no hour runs.
    */
  val discountText: String =
    """package com.example.pricing;
      |
      |public final class Discount {
      |  private Discount() {}
      |
      |  public static int of(int amount) {
      |    if (amount > 100) {
      |      return amount / 10;
      |    }
      |    return 0;
      |  }
      |
      |  public static int never(int amount) {
      |    int doubled = amount * 2;
      |    int more = doubled + 1;
      |
      |    return more;
      |  }
      |}
      |""".stripMargin

  private val sources = Map(
    discount -> discountText,
    "com/example/pricing/DiscountSpec.java" ->
      """package com.example.pricing;
        |public class DiscountSpec {
        |  public int smallOrder() { return Discount.of(5); }
        |  public static class Orders { public int large() { return 500; } }
        |}
        |""".stripMargin,
    "com/example/pricing/DiscountTest.java" ->
      """package com.example.pricing;
        |public class DiscountTest {
        |  public int largeOrder() { return Discount.of(500); }
        |  public static class Orders { public int small() { return 5; } }
        |}
        |""".stripMargin,
    "com/example/pricing/PricingAdapter.java" ->
      """package com.example.pricing;
        |public class PricingAdapter {
        |  public String handler() { return "price-order"; }
        |  public static class Input { public int amount() { return 5; } }
        |}
        |""".stripMargin,
    "com/example/pricing/Fixtures.java" ->
      """package com.example.pricing;
        |public class Fixtures { public int amount() { return 5; } }
        |""".stripMargin,
    "com/example/shipping/Parcel.java" ->
      """package com.example.shipping;
        |public class Parcel { public int weight() { return 2; } }
        |""".stripMargin
  )

  private val testClass = "com/example/pricing/Fixtures.class"

  val unpacked: Resource[IO, PricingImage] =
    TemporaryFiles[IO].tempDirectory.map(_.toNioPath).evalMap(folder => IO.blocking(build(folder)))

  private def build(temporary: Path): PricingImage =
    val folder = Files.createDirectories(temporary.resolve("image"))
    val classes = Files.createDirectories(temporary.resolve("classes"))
    val jars = Files.createDirectories(folder.resolve(ImageManifest.jarsFolder))
    JavaCode.compile(sources, folder.resolve(ImageManifest.sourcesFolder).resolve(sourceRoot), classes)
    JavaCode.jar(jars.resolve("pricing.jar"), classes)(_ != testClass)
    JavaCode.jar(jars.resolve("pricing-tests.jar"), classes)(_ == testClass)
    val manifest = ImageManifest(
      commit = commit("3f2a9c1d"),
      builtAt = Instant.parse("2026-12-08T03:00:00Z"),
      adapterApi = 1,
      handlers = List(ImageHandler(handler, adapter)),
      classPath = List("pricing.jar"),
      testJars = List("pricing-tests.jar"),
      sourceRoots = List(sourceRoot)
    )
    Files.writeString(folder.resolve(ImageManifest.fileName), manifest.asJson.noSpaces)
    PricingImage(folder, manifest, classes)
