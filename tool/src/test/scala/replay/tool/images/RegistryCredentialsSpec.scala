package replay.tool.images

import cats.effect.{IO, Resource}
import com.comcast.ip4s.{host, port}
import munit.CatsEffectSuite
import org.http4s.ember.server.EmberServerBuilder
import org.http4s.headers.Location
import org.http4s.{Header, HttpApp, Request, Response, Status, Uri}
import org.typelevel.ci.*
import replay.domain.Digest
import replay.registryauth.Credentials
import replay.tool.images.FakeRegistry.{ok, tags}
import replay.tool.images.ImageFailure.RegistryFailed

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.duration.DurationInt

class RegistryCredentialsSpec extends CatsEffectSuite:

  override def munitIOTimeout = 2.minutes

  private val reader = Credentials("reader", "reader-secret")
  private val readerToken = "Bearer let-reader-read"
  private val askForPassword = """Basic realm="registry""""

  private final case class Asked(target: String, authorization: Option[String])
  private final case class Server(url: URI, asked: IO[List[Asked]])

  /** A server at an address of its own, which makes it another host to a client. It notes what it is asked and by whom.
    */
  private def server(answer: Request[IO] => IO[Response[IO]]): Resource[IO, Server] =
    for
      asked <- Resource.eval(IO.ref(List.empty[Asked]))
      noting = HttpApp[IO]: request =>
        val authorization = request.headers.get(ci"Authorization").map(_.head.value)
        asked.update(_ :+ Asked(request.uri.renderString, authorization)) >> answer(request)
      listening <- EmberServerBuilder
        .default[IO]
        .withHost(host"127.0.0.1")
        .withPort(port"0")
        .withShutdownTimeout(0.seconds)
        .withHttpApp(noting)
        .build
    yield Server(URI.create(s"http://127.0.0.1:${listening.address.getPort}"), asked.get)

  /** What a registry answers: `answers` to whoever sends `accepted`, and `challenge` to everyone else. */
  private def registry(challenge: String, accepted: String)(
      answers: Map[String, IO[Response[IO]]]
  ): Request[IO] => IO[Response[IO]] = request =>
    if request.headers.get(ci"Authorization").exists(_.head.value == accepted) then
      FakeRegistry.app(answers).run(request)
    else IO.pure(refusal(challenge))

  private def refusal(challenge: String): Response[IO] =
    Response[IO](Status.Unauthorized).putHeaders(Header.Raw(ci"WWW-Authenticate", challenge))

  /** A token service that gives the reader's token to the reader alone. */
  private val tokenService: Request[IO] => IO[Response[IO]] = request =>
    if request.headers.get(ci"Authorization").exists(_.head.value == reader.basic) then
      ok("""{"token":"let-reader-read"}""".getBytes(UTF_8))
    else IO.pure(Response[IO](Status.Unauthorized))

  private def askForToken(tokenService: URI): String = s"""Bearer realm="$tokenService/token",service="registry.test""""

  private def reading(url: URI, credentials: Option[Credentials]): Resource[IO, Registry] =
    val settings = FakeRegistry.settings.copy(url = url, credentials = credentials, timeout = 5.seconds)
    Registry.client(settings).map(Registry(_, settings))

  test("a registry that asks for a user and a password is read as the user of the settings, who is named once asked"):
    server(registry(askForPassword, accepted = reader.basic)(Map(tags("PR-7")))).use: server =>
      reading(server.url, Some(reader)).use: registry =>
        for
          first <- registry.tags
          again <- registry.tags
          seen <- server.asked
        yield
          assertEquals((first, again), (Right(List("PR-7")), Right(List("PR-7"))))
          assertEquals(seen.map(_.authorization), List(None, Some(reader.basic), Some(reader.basic)))

  test("a registry that asks for a token is read with the token its token service gives the user, asked for once"):
    val servers =
      for
        tokens <- server(tokenService)
        served <- server(registry(askForToken(tokens.url), accepted = readerToken)(Map(tags("PR-7"))))
        registry <- reading(served.url, Some(reader))
      yield (registry, served, tokens)

    servers.use: (registry, served, tokens) =>
      for
        first <- registry.tags
        again <- registry.tags
        seen <- served.asked
        tokenRequests <- tokens.asked
      yield
        assertEquals((first, again), (Right(List("PR-7")), Right(List("PR-7"))))
        assertEquals(seen.map(_.authorization), List(None, Some(readerToken), Some(readerToken)))
        assertEquals(
          tokenRequests,
          List(
            Asked("/token?service=registry.test&scope=repository%3Areplay%2Fhandler%3Apull", Some(reader.basic))
          )
        )

  private val layer = Fixtures.gzipTarOf("jars/handler.jar" -> "the classes")
  private val listed = Layer(Digest.of(layer), layer.length.toLong)

  /** A registry that sends whoever it lets in for the layer on to a store at another address. */
  private def sendingTo(store: URI): Request[IO] => IO[Response[IO]] =
    val moved = Response[IO](Status.TemporaryRedirect)
      .putHeaders(Location(Uri.unsafeFromString(s"$store/stored/layer")))
    registry(askForPassword, accepted = reader.basic)(Map(s"/blobs/${listed.digest.text}" -> IO.pure(moved)))

  private def download(registry: Registry): IO[Either[ImageFailure, List[Byte]]] =
    registry.blob(listed)(_.compile.toList.map(Right(_)))

  test("a layer the registry keeps on another host is read from there, and that host is not told who reads"):
    val servers =
      for
        store <- server(_ => ok(layer))
        served <- server(sendingTo(store.url))
        registry <- reading(served.url, Some(reader))
      yield (registry, store)

    servers.use: (registry, store) =>
      for
        read <- download(registry)
        seenByStore <- store.asked
      yield
        assertEquals(read, Right(layer.toList))
        assertEquals(seenByStore, List(Asked("/stored/layer", None)))

  test("another host that asks who reads is not answered"):
    val servers =
      for
        store <- server(_ => IO.pure(refusal("""Basic realm="store"""")))
        served <- server(sendingTo(store.url))
        registry <- reading(served.url, Some(reader))
      yield (registry, store)

    servers.use: (registry, store) =>
      for
        read <- download(registry)
        seenByStore <- store.asked
      yield
        assertEquals(read, Left(RegistryFailed(RegistryFault.Status(401))))
        assertEquals(seenByStore, List(Asked("/stored/layer", None)))

  test("a registry that refuses the password is a registry failure with its status, asked no third time"):
    val stranger = Credentials("reader", "not-the-secret")

    server(registry(askForPassword, accepted = reader.basic)(Map(tags("PR-7")))).use: server =>
      reading(server.url, Some(stranger)).use: registry =>
        for
          read <- registry.tags
          seen <- server.asked
        yield
          assertEquals(read, Left(RegistryFailed(RegistryFault.Status(401))))
          assertEquals(seen.map(_.authorization), List(None, Some(stranger.basic)))

  test("a registry that asks who reads is a registry failure when the settings name no user"):
    server(registry(askForPassword, accepted = reader.basic)(Map(tags("PR-7")))).use: server =>
      reading(server.url, credentials = None).use: registry =>
        for
          read <- registry.tags
          seen <- server.asked
        yield
          assertEquals(read, Left(RegistryFailed(RegistryFault.Status(401))))
          assertEquals(seen.size, 1)

  for (status, retried) <- List(Status.Unauthorized -> false, Status.ServiceUnavailable -> true) do
    test(s"a token service that answers ${status.code} fails the read with that status"):
      val servers =
        for
          tokens <- server(_ => IO.pure(Response[IO](status)))
          served <- server(registry(askForToken(tokens.url), accepted = readerToken)(Map(tags("PR-7"))))
          registry <- reading(served.url, Some(reader))
        yield registry

      servers
        .use(_.tags)
        .map: read =>
          assertEquals(read, Left(RegistryFailed(RegistryFault.Status(status.code))))
          assertEquals(read.left.exists(_.retryable), retried)

  for (what, answer) <- List(
      "without a token" -> ok("{}".getBytes(UTF_8)),
      "with far more than a token" ->
        ok("""{"token":"let-reader-read"}""".getBytes(UTF_8) ++ Array.fill[Byte](SmallBody.Limit)(' '))
    )
  do
    test(s"a token service that answers $what leaves the registry's refusal"):
      val servers =
        for
          tokens <- server(_ => answer)
          served <- server(registry(askForToken(tokens.url), accepted = readerToken)(Map(tags("PR-7"))))
          registry <- reading(served.url, Some(reader))
        yield registry

      servers.use(_.tags).assertEquals(Left(RegistryFailed(RegistryFault.Status(401))))

  /** The line `htpasswd -nbB reader reader-secret` printed: the registry takes bcrypt only. */
  private val htpasswd = "reader:$2y$05$hLZXQh4WQVkJpudRltHDhOA2vVsM7KuALU7ZuY9BQCcs6UYs36fN2\n"

  test("registry:2 with a password file answers the user of the settings and no one else"):
    RegistryContainer
      .withPasswordFile(htpasswd)
      .use: url =>
        for
          asReader <- reading(url, Some(reader)).use(registry => registry.ping >> registry.tags)
          asNoOne <- reading(url, credentials = None).use(registry => registry.ping.attempt.product(registry.tags))
        yield
          assertEquals(asReader, Right(Nil))
          assert(asNoOne._1.isLeft)
          assertEquals(asNoOne._2, Left(RegistryFailed(RegistryFault.Status(401))))
