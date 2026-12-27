package replay.tool.images

import cats.effect.{IO, Resource}
import com.comcast.ip4s.{host, port}
import fs2.Stream
import munit.CatsEffectSuite
import org.http4s.client.Client
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.{Response, Status}
import replay.domain.Digest
import replay.tool.images.FakeRegistry.{answering, ok, serving, tags}
import replay.tool.images.Fixtures.*
import replay.tool.images.ImageFailure.{NotAReplayImage, RegistryFailed, UnknownImage}
import replay.tool.images.ImageReference.Tag
import replay.tool.images.RegistryFault.*
import replay.testing.ClosedPort
import replay.tool.settings.{ByteSize, ImageCacheSettings}

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.duration.DurationInt

class RegistryFailuresSpec extends CatsEffectSuite:

  override def munitIOTimeout = 30.seconds

  private val built = image(commit("a"))

  private def pulled(
      registry: Registry,
      pin: ImagePin,
      largest: ByteSize = ByteSize.megabytes(64)
  ): IO[(Either[ImageFailure, ImageFolder], Set[String])] =
    temporaryFolder.use: folder =>
      for
        cache <- ImageCache.open(ImageCacheSettings(folder, ByteSize.megabytes(64)), ImagePull(registry, largest).into)
        found <- cache.use(pin).use(IO.pure)
      yield (found, namesIn(folder))

  test("a registry nothing listens at is unreachable, for a listing, an image and a pull"):
    val settings = FakeRegistry.settings.copy(url = ClosedPort.address(), timeout = 2.seconds)

    Registry
      .client(settings)
      .use: client =>
        val registry = Registry(client, settings)
        for
          images <- Images(registry)
          listed <- images.list
          one <- images.image(Tag(pullRequest(7)))
          pull <- pulled(registry, built.pin).map(_._1)
        yield
          val unreachable = Left(RegistryFailed(Unreachable("java.net.ConnectException")))
          assertEquals(listed, unreachable)
          assertEquals(one, unreachable)
          assertEquals(pull, unreachable)

  test("a registry nothing listens at fails a ping"):
    val settings = FakeRegistry.settings.copy(url = ClosedPort.address(), timeout = 2.seconds)

    Registry.client(settings).use(Registry(_, settings).ping.attempt).map(answer => assert(answer.isLeft, answer))

  test("a registry that does not answer in time is unreachable"):
    val registry = Registry(Client.fromHttpApp(org.http4s.HttpApp[IO](_ => IO.never)), FakeRegistry.settings)

    registry.tags.assertEquals(Left(RegistryFailed(Unreachable("java.util.concurrent.TimeoutException"))))

  /** A registry on a real socket, so that what stops arriving is the bytes themselves. Its timeout leaves room for the
    * first request of a cold client and server.
    */
  private def listening(answers: Map[String, IO[Response[IO]]]): Resource[IO, Registry] =
    for
      server <- EmberServerBuilder
        .default[IO]
        .withHost(host"127.0.0.1")
        .withPort(port"0")
        .withShutdownTimeout(0.seconds)
        .withHttpApp(FakeRegistry.app(answers))
        .build
      address = URI.create(s"http://127.0.0.1:${server.address.getPort}")
      settings = FakeRegistry.settings.copy(url = address, timeout = 5.seconds)
      client <- Registry.client(settings)
    yield Registry(client, settings)

  test("a layer that stops arriving, or never starts to, fails the pull when the timeout has passed"):
    val stopping = image(commit("b"))
    val silent = image(commit("c"))
    val firstBytes = Stream.emits(stopping.jarsLayer.take(10)) ++ Stream.never[IO]
    val stops = s"/blobs/${Digest.of(stopping.jarsLayer).text}" -> IO.pure(Response[IO]().withEntity(firstBytes))
    val neverStarts = s"/blobs/${Digest.of(silent.jarsLayer).text}" -> IO.never[Response[IO]]

    listening(serving(stopping, "PR-7") ++ serving(silent, "PR-8") + stops + neverStarts).use: registry =>
      val timedOut = RegistryFailed(Unreachable("java.util.concurrent.TimeoutException"))
      pulled(registry, stopping.pin)
        .both(pulled(registry, silent.pin))
        .assertEquals(((Left(timedOut), Set.empty[String]), (Left(timedOut), Set.empty[String])))

  test("an answer of 500 is a registry failure that keeps the status and nothing of the body"):
    val failing = IO.pure(Response[IO](Status.InternalServerError).withEntity("CANARY in an error page"))
    val registry = answering(Map("/tags/list" -> failing, "/manifests/PR-7" -> failing))

    for
      _ <- registry.tags.assertEquals(Left(RegistryFailed(RegistryFault.Status(500))))
      _ <- registry.manifest("PR-7").assertEquals(Left(RegistryFailed(RegistryFault.Status(500))))
    yield ()

  test("a tag list that is not JSON is malformed"):
    answering(Map("/tags/list" -> ok("<html>".getBytes(UTF_8)))).tags.assertEquals(Left(RegistryFailed(Malformed)))

  test("a tag list or a manifest far larger than any there is, is malformed"):
    val padding = Array.fill[Byte](SmallBody.Limit)(' ')
    val tagList = """{"tags":["PR-7"]}""".getBytes(UTF_8) ++ padding
    val manifest = built.registryManifest() ++ padding
    val registry = answering(Map("/tags/list" -> ok(tagList), "/manifests/PR-7" -> ok(manifest)))

    for
      _ <- registry.tags.assertEquals(Left(RegistryFailed(Malformed)))
      _ <- registry.manifest("PR-7").assertEquals(Left(RegistryFailed(Malformed)))
    yield ()

  test("an image that does not have three layers is not a replay image"):
    val twoLayers = built.registryManifest(built.layers.take(2))

    answering(Map("/manifests/PR-7" -> ok(twoLayers))).manifest("PR-7").assertEquals(Left(NotAReplayImage))

  test("an image whose manifest.json does not read as one is not a replay image, for a look at it and for a pull"):
    val unreadable = built.copy(manifestText = Some("CANARY not a manifest"))
    val registry = answering(serving(unreadable, "PR-7"))

    for
      images <- Images(registry)
      _ <- images.image(Tag(pullRequest(7))).assertEquals(Left(NotAReplayImage))
      _ <- pulled(registry, unreadable.pin).assertEquals((Left(NotAReplayImage), Set.empty[String]))
    yield ()

  test("a pull request tag that names something else than a replay image is left out of the list"):
    val other = image(commit("b"))
    val notAnImage = "/manifests/PR-8" -> ok(other.registryManifest(other.layers.take(1)))
    val registry = answering(serving(built, "PR-7") + notAnImage + tags("PR-7", "PR-8"))

    for
      images <- Images(registry)
      listed <- images.list
    yield assertEquals(listed.map(_.images.map(_.tag)), Right(List(Some("PR-7"))))

  test("one registry failure fails the whole list"):
    val failing = "/manifests/PR-8" -> IO.pure(Response[IO](Status.BadGateway))
    val registry = answering(serving(built, "PR-7") + failing + tags("PR-7", "PR-8"))

    for
      images <- Images(registry)
      listed <- images.list
    yield assertEquals(listed, Left(RegistryFailed(RegistryFault.Status(502))))

  test("a layer whose bytes are not those of its digest fails the pull and leaves nothing in the cache"):
    val tampered = gzipTarOf("jars/handler.jar" -> "other classes")
    val registry = answering(serving(built, "PR-7", Some(built.layers.init :+ tampered)))

    pulled(registry, built.pin).assertEquals((Left(RegistryFailed(DigestMismatch)), Set.empty[String]))

  test("an image whose manifest states more than an image may take is refused before a layer is downloaded"):
    val stated = built.layers.map(_.length).sum.toLong
    val withoutLayers = serving(built, "PR-7").filter((path, _) => path.startsWith("/manifests/"))

    pulled(answering(withoutLayers), built.pin, largest = ByteSize.bytes(stated - 1))
      .assertEquals((Left(RegistryFailed(TooLarge)), Set.empty[String]))

  test("an image that unpacks to more than an image may take fails the pull and leaves nothing in the cache"):
    val swelling = built.copy(jars = Map("handler.jar" -> "0" * (2 * 1024 * 1024)))

    pulled(answering(serving(swelling, "PR-7")), swelling.pin, largest = ByteSize.megabytes(1))
      .assertEquals((Left(RegistryFailed(TooLarge)), Set.empty[String]))

  test("a layer with an entry that leaves the image's folder fails the pull and leaves nothing in the cache"):
    val climbing = built.copy(jars = Map("../../escaped.jar" -> "out"))

    pulled(answering(serving(climbing, "PR-7")), climbing.pin)
      .assertEquals((Left(RegistryFailed(UnsafeEntry)), Set.empty[String]))

  test("a layer the registry no longer has fails the pull as an unknown image and leaves nothing in the cache"):
    val withoutJars = serving(built, "PR-7") - s"/blobs/${Digest.of(built.jarsLayer).text}"

    pulled(answering(withoutJars), built.pin).assertEquals((Left(UnknownImage), Set.empty[String]))

  test("a manifest that is not the one the pin's digest names fails the pull"):
    val other = image(commit("b"))
    val registry = answering(Map(s"/manifests/${built.digest.text}" -> ok(other.registryManifest())))

    pulled(registry, built.pin).assertEquals((Left(RegistryFailed(DigestMismatch)), Set.empty[String]))
