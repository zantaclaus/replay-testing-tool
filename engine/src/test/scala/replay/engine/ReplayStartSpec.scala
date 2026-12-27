package replay.engine

import munit.FunSuite
import replay.adapter.AdapterApi
import replay.domain.ImageHandler
import replay.engine.fixture.{EchoHandler, ImageFolder}
import replay.protocol.{AdapterFault, DescribeFailure, FromEngine, Protocol, StartFailure}

import java.nio.file.{Files, Path}

class ReplayStartSpec extends FunSuite:

  private lazy val echoJar = EchoHandler.jar(Files.createTempDirectory("echo"))

  private def image(handlers: List[ImageHandler], adapterApi: Int = AdapterApi.VERSION): Path =
    ImageFolder.create(Files.createTempDirectory("image"), echoJar, ImageFolder.manifest(handlers, adapterApi))

  private val echo = ImageHandler("echo", EchoHandler.AdapterClass)

  private def notLoaded(fault: DescribeFailure) =
    Some(FromEngine.StartFailed(StartFailure.AdapterNotLoaded, Some(fault)))

  test("the adapter of the replay's handler is loaded from the image"):
    val loaded = ReplayMode.adapter(image(List(echo)), "echo")

    assertEquals(loaded.map(_.description.handler), Right("echo"))

  test("an image built against a newer adapter-api than the engine has cannot start"):
    val newer = image(List(echo), adapterApi = AdapterApi.VERSION + 1)

    assertEquals(
      ReplayMode.adapter(newer, "echo").left.toOption,
      Some(FromEngine.StartFailed(StartFailure.AdapterApiUnsupported, fault = None))
    )

  test("the adapter-api version the tool refuses newer images by is the engine's own"):
    assertEquals(Protocol.AdapterApiVersion, AdapterApi.VERSION)

  test("an image built against an older adapter-api starts"):
    assert(ReplayMode.adapter(image(List(echo), adapterApi = AdapterApi.VERSION - 1), "echo").isRight)

  test("a handler the image does not list cannot start"):
    assertEquals(
      ReplayMode.adapter(image(List(echo)), "release-order").left.toOption,
      notLoaded(DescribeFailure(AdapterFault.NoAdapter, adapter = None))
    )

  test("an adapter class the image does not hold cannot start, and the failure names the class"):
    val gone = image(List(ImageHandler("echo", "fixture.Gone")))

    assertEquals(
      ReplayMode.adapter(gone, "echo").left.toOption,
      notLoaded(DescribeFailure(AdapterFault.AdapterClassNotFound, Some("fixture.Gone")))
    )

  test("a folder without a manifest cannot start"):
    val empty = Files.createTempDirectory("empty")

    assertEquals(
      ReplayMode.adapter(empty, "echo").left.toOption,
      notLoaded(DescribeFailure(AdapterFault.UnreadableImage, adapter = None))
    )
