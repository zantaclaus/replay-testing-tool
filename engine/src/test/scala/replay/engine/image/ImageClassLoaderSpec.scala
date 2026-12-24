package replay.engine.image

import munit.FunSuite
import replay.adapter.ReplayAdapter
import replay.engine.fixture.EchoHandler

import java.nio.file.Files
import scala.util.Try

class ImageClassLoaderSpec extends FunSuite:

  private val jar = EchoHandler.jar(Files.createTempDirectory("echo"))
  private val loader = ImageClassLoader(List(jar))

  private def echoAdapter: ReplayAdapter[?] =
    Adapters.load(loader, EchoHandler.AdapterClass).fold(failure => fail(failure.fault.word), identity).make()

  private def replayed[I](adapter: ReplayAdapter[I], input: String): String =
    adapter.replay(adapter.input(input), (_, _, request) => request)

  test("the adapter contract comes from the engine, also when the image bundles a copy of its own"):
    assert(jarHolds("replay/adapter/ReplayAdapter.class"))

    assertEquals(loader.loadClass(classOf[ReplayAdapter[?]].getName), classOf[ReplayAdapter[?]])

  test("an adapter of an image that bundles its own contract still loads and replays"):
    assertEquals(replayed(echoAdapter, """{"order":1}"""), EchoHandler.output("""{"order":1}""", onLaneThread = false))

  test("a class named like one of the engine's libraries is the image's own"):
    val imagesJson = loader.loadClass("io.circe.Json")

    assertEquals(imagesJson.getClassLoader, loader)
    assertNotEquals(imagesJson, classOf[io.circe.Json])

  test("the image sees nothing of the engine but the contract"):
    assert(Try(loader.loadClass("replay.engine.Main")).isFailure)
    assert(Try(loader.loadClass("replay.domain.Hour")).isFailure)
    assert(Try(loader.loadClass("scala.Option")).isFailure)

  test("the image sees the JDK"):
    assertEquals(loader.loadClass("java.sql.Timestamp"), classOf[java.sql.Timestamp])

  private def jarHolds(entry: String): Boolean =
    scala.util.Using.resource(new java.util.jar.JarFile(jar.toFile))(_.getEntry(entry) != null)
