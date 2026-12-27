package replay.tool.coverage

import cats.effect.IO
import fs2.Stream
import munit.CatsEffectSuite
import replay.domain.CoverageScope
import replay.tool.images.ImageFolder
import replay.tool.report.{CoverageFile, Gap, GapKind, LineCounts, LineRange}

import java.nio.file.Files

class AnalysisSpec extends CatsEffectSuite:

  private val image = ResourceSuiteLocalFixture("image", PricingImage.unpacked)

  override def munitFixtures = List(image)

  private def analyse(
      hours: List[Array[Byte]],
      scope: CoverageScope = PricingImage.scope,
      image: ImageFolder = image().imageFolder
  ): IO[AnalysedCode] =
    val classes = MeasuredClasses.of(scope, PricingImage.adapter).fold(warning => fail(warning.word), identity)
    ExecutionMerge.union(Stream.emits(hours)).flatMap(Analysis.analyse(image, classes, _))

  private def discount(hours: Array[Byte]*): IO[CoverageFile] =
    analyse(hours.toList).map(_.files.find(_.path == PricingImage.discount).getOrElse(fail("Discount not measured")))

  private val everything = CoverageScope(includes = List("*"), excludes = Nil)

  test("a line that ran is covered, a line that did not is missed, a branch not taken leaves its line partly covered"):
    assertIO(
      discount(image().hour(amount = 5)),
      CoverageFile(
        path = "com/example/pricing/Discount.java",
        lines = LineCounts(covered = 1, partlyCovered = 1, missed = 4),
        gaps = List(
          Gap(LineRange(7, 7), GapKind.PartlyCovered),
          Gap(LineRange(8, 8), GapKind.Missed),
          Gap(LineRange(14, 15), GapKind.Missed),
          Gap(LineRange(17, 17), GapKind.Missed)
        ),
        coveredLines = List(LineRange(10, 10)),
        sourceSkipped = None
      )
    )

  test("hours that took different branches cover together what neither covered alone"):
    assertIO(
      discount(image().hour(amount = 5), image().hour(amount = 500)),
      CoverageFile(
        path = "com/example/pricing/Discount.java",
        lines = LineCounts(covered = 3, partlyCovered = 0, missed = 3),
        gaps = List(Gap(LineRange(14, 15), GapKind.Missed), Gap(LineRange(17, 17), GapKind.Missed)),
        coveredLines = List(LineRange(7, 8), LineRange(10, 10)),
        sourceSkipped = None
      )
    )

  test("a replay that ran nothing of a class misses every line of it"):
    discount().map: file =>
      assertEquals(file.lines, LineCounts(covered = 0, partlyCovered = 0, missed = 6))
      assertEquals(file.coveredLines, Nil)

  test("a line without code between two missed lines ends the gap"):
    discount().map: file =>
      assertEquals(
        file.gaps.map(_.lines),
        List(LineRange(7, 8), LineRange(10, 10), LineRange(14, 15), LineRange(17, 17))
      )

  test("only the code under test is measured: one class, one file"):
    analyse(List(image().hour(amount = 5))).map: code =>
      assertEquals(code.classes, 1)
      assertEquals(code.files.map(_.path), List("com/example/pricing/Discount.java"))

  test("a class named *Spec or *Test, and what is nested in it, is never measured, though its jar is analysed"):
    analyse(Nil, scope = everything).map: code =>
      val paths = code.files.map(_.path)
      assert(!paths.contains("com/example/pricing/DiscountSpec.java"))
      assert(!paths.contains("com/example/pricing/DiscountTest.java"))

  test("the adapter, and what is nested in it, is never measured"):
    analyse(Nil, scope = everything).map: code =>
      assert(!code.files.map(_.path).contains("com/example/pricing/PricingAdapter.java"))

  test("a class outside the scope is measured only when the scope is widened to it"):
    for
      inScope <- analyse(Nil)
      widened <- analyse(Nil, scope = everything)
    yield
      assert(!inScope.files.map(_.path).contains("com/example/shipping/Parcel.java"))
      assert(widened.files.map(_.path).contains("com/example/shipping/Parcel.java"))

  test("a test jar is never analysed, even when the class path lists it"):
    val listed = image().manifest.copy(classPath = image().manifest.classPath ++ image().manifest.testJars)

    analyse(Nil, scope = everything, image = ImageFolder(image().folder, listed)).map: code =>
      assert(!code.files.map(_.path).contains("com/example/pricing/Fixtures.java"))

  test("of a class that two jars hold differently, the one the class loader takes is measured: the first"):
    PricingImage.unpacked.use: twice =>
      val other = twice.folder.resolveSibling("other")
      val shorter = "package com.example.pricing; public final class Discount { public static int of() { return 0; } }"
      val listed = twice.manifest.copy(classPath = twice.manifest.classPath :+ "older-pricing.jar")
      for
        _ <- IO.blocking:
          val classes = Files.createDirectories(other.resolve("classes"))
          JavaCode.compile(Map(PricingImage.discount -> shorter), other.resolve("sources"), classes)
          JavaCode.jar(twice.imageFolder.jars.resolve("older-pricing.jar"), classes)(_ => true)
        code <- analyse(List(twice.hour(amount = 5)), image = ImageFolder(twice.folder, listed))
      yield
        assertEquals(code.classes, 1)
        assertEquals(code.files.map(_.lines), List(LineCounts(covered = 1, partlyCovered = 1, missed = 4)))

  test("the same jar is analysed when the manifest does not call it a test jar"):
    val asCode = image().manifest.copy(classPath = image().manifest.testJars, testJars = Nil)

    analyse(Nil, scope = everything, image = ImageFolder(image().folder, asCode)).map: code =>
      assertEquals(code.files.map(_.path), List("com/example/pricing/Fixtures.java"))
