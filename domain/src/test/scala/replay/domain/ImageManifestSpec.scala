package replay.domain

import io.circe.syntax.*
import munit.FunSuite
import replay.domain.Fixtures.commit

import java.time.Instant

class ImageManifestSpec extends FunSuite:

  private val manifest = ImageManifest(
    commit = commit("4f1c2d3e"),
    builtAt = Instant.parse("2026-12-01T02:00:00Z"),
    adapterApi = 1,
    handlers = List(ImageHandler("allocate-order", "com.example.AllocateOrderAdapter")),
    classPath = List("handler.jar", "1/handler.jar"),
    testJars = List("handler-tests.jar"),
    sourceRoots = List("src/main/scala")
  )

  test("a manifest reads back from what was written"):
    assertEquals(manifest.asJson.as[ImageManifest], Right(manifest))

  for jar <- List("", "..", "../other/jars/handler.jar", "lib/../../handler.jar", "/opt/replay/engine/engine.jar") do
    test(s"a manifest whose jar '$jar' is not under the jars layer does not read"):
      val onClassPath = manifest.copy(classPath = manifest.classPath :+ jar)
      val amongTestJars = manifest.copy(testJars = List(jar))

      assertEquals(List(onClassPath, amongTestJars).map(_.asJson.as[ImageManifest].isLeft), List(true, true))
