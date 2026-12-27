package replay.imagebuild

import com.dimafeng.testcontainers.GenericContainer
import com.dimafeng.testcontainers.munit.TestContainerForAll
import com.sun.net.httpserver.{HttpExchange, HttpServer}
import munit.FunSuite
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.Transferable
import replay.imagebuild.Fixtures.*
import replay.registryauth.Credentials

import java.net.{InetSocketAddress, URI}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import scala.jdk.CollectionConverters.*
import scala.util.Using

class RegistryCredentialsSpec extends FunSuite with TestContainerForAll:

  private val ci = Credentials("ci", "ci-secret")

  /** The line `htpasswd -nbB ci ci-secret` printed: the registry takes bcrypt only. */
  private val htpasswd = "ci:$2y$05$FecTHh/.j28tEBFAw7gRg.BG5Ep4VyxLBirPpxElv2AA/gv6Hb2WK\n"

  /** A registry that lets only `ci` in, by Basic authentication. */
  override val containerDef: GenericContainer.Def[GenericContainer] =
    new GenericContainer.Def(
      GenericContainer(
        "registry:2",
        exposedPorts = Seq(5000),
        env = Map(
          "REGISTRY_AUTH" -> "htpasswd",
          "REGISTRY_AUTH_HTPASSWD_REALM" -> "Registry Realm",
          "REGISTRY_AUTH_HTPASSWD_PATH" -> "/auth/htpasswd"
        ),
        waitStrategy = Wait.forHttp("/v2/").forStatusCode(401)
      ).configure(registry => registry.withCopyToContainer(Transferable.of(htpasswd), "/auth/htpasswd"): Unit)
    ) {}

  private lazy val image: BuiltImage = ImageBuild.image(build(List(ordersJar())), BuiltAt, newFolder()).toOption.get

  private def urlOf(registry: GenericContainer): URI =
    URI.create(s"http://${registry.host}:${registry.mappedPort(5000)}")

  private def registry(url: URI, repository: String, credentials: Option[Credentials]): Registry =
    new Registry(url, repository, credentials, Duration.ofSeconds(5), Duration.ofSeconds(30))

  test("a registry that asks for a user and a password takes the image from that user"):
    withContainers: container =>
      val pushed = registry(urlOf(container), "replay/basic", Some(ci)).push(image, List(commit.text, "PR-7"))

      assertEquals(pushed, Right(()))
      assertEquals(
        new RegistryReader(urlOf(container), "replay/basic", Some(ci)).tags.sorted,
        List(commit.text, "PR-7").sorted
      )

  test("a registry that asks for a user and a password refuses a wrong password, and the failure does not repeat it"):
    withContainers: container =>
      val pushed =
        registry(urlOf(container), "replay/wrong", Some(Credentials("ci", "not-the-secret")))
          .push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.Refused("a blob check", 401)))
      assert(!pushed.left.exists(_.message.contains("not-the-secret")))

  test("a registry that asks for a user and a password takes nothing from a push without credentials"):
    withContainers: container =>
      val pushed = registry(urlOf(container), "replay/anonymous", None).push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.CredentialsNeeded("a blob check")))
      assert(!new RegistryReader(urlOf(container), "replay/anonymous", Some(ci)).holdsRepository)

  /** A registry that sends whoever comes without its token to its token service, and a token service that gives the
    * token to `ci` alone. It remembers what it was asked.
    */
  private final class TokenRegistry(tokenAnswer: String) extends AutoCloseable:
    private val server = HttpServer.create(new InetSocketAddress("localhost", 0), 0)
    private val seen = new CopyOnWriteArrayList[String]

    val url: URI = URI.create(s"http://localhost:${server.getAddress.getPort}")

    server.createContext("/token", exchange => answer(exchange, tokenRequest(exchange)))
    server.createContext("/v2/", exchange => answer(exchange, registryRequest(exchange)))
    server.start()

    def asked: List[String] = seen.asScala.toList

    private def tokenRequest(exchange: HttpExchange): (Int, String) =
      seen.add(s"GET /token?${exchange.getRequestURI.getQuery}")
      if exchange.getRequestHeaders.getFirst("Authorization") == ci.basic then (200, tokenAnswer) else (401, "")

    private def registryRequest(exchange: HttpExchange): (Int, String) =
      val authorization = Option(exchange.getRequestHeaders.getFirst("Authorization"))
      seen.add(s"${exchange.getRequestMethod} ${authorization.fold("without a token")(_ => "with a token")}")
      if authorization.contains("Bearer let-ci-push") then
        (if exchange.getRequestMethod == "HEAD" then 200 else 201, "")
      else
        val challenge =
          s"""Bearer realm="$url/token",service="registry.test",scope="repository:replay/orders:pull,push""""
        exchange.getResponseHeaders.add("WWW-Authenticate", challenge)
        (401, "")

    private def answer(exchange: HttpExchange, statusAndBody: (Int, String)): Unit =
      val (status, body) = statusAndBody
      val bytes = body.getBytes(UTF_8)
      val withoutBody = exchange.getRequestMethod == "HEAD" || bytes.isEmpty
      exchange.sendResponseHeaders(status, if withoutBody then -1 else bytes.length)
      if !withoutBody then exchange.getResponseBody.write(bytes)
      exchange.close()

    def close(): Unit = server.stop(0)

  test("a registry that asks for a token gets one from its token service, once, and takes the image with it"):
    Using.resource(new TokenRegistry("""{"token":"let-ci-push"}""")): tokens =>
      val pushed = registry(tokens.url, "replay/orders", Some(ci)).push(image, List(commit.text))

      assertEquals(pushed, Right(()))
      assertEquals(
        tokens.asked.take(3),
        List(
          "HEAD without a token",
          "GET /token?service=registry.test&scope=repository:replay/orders:pull,push",
          "HEAD with a token"
        )
      )
      assertEquals(tokens.asked.drop(3).distinct, List("HEAD with a token", "PUT with a token"))

  test("a token service may name its token access_token"):
    Using.resource(new TokenRegistry("""{"access_token":"let-ci-push"}""")): tokens =>
      assertEquals(registry(tokens.url, "replay/orders", Some(ci)).push(image, List(commit.text)), Right(()))

  test("a token service that refuses the user fails the push at the token request"):
    Using.resource(new TokenRegistry("""{"token":"let-ci-push"}""")): tokens =>
      val stranger = Credentials("stranger", "stranger-secret")

      val pushed = registry(tokens.url, "replay/orders", Some(stranger)).push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.Refused("a token request", 401)))

  test("a token service that answers without a token fails the push"):
    Using.resource(new TokenRegistry("{}")): tokens =>
      val pushed = registry(tokens.url, "replay/orders", Some(ci)).push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.NoToken))
      assertEquals(pushed.left.map(_.message), Left("the registry's token service answered without a token"))

  /** A registry that lets only `ci` in and sends every upload on to a blob store at another address. The store answers
    * `storeStatus` and remembers the `Authorization` of each request that reached it.
    */
  private final class RegistryWithBlobStore(storeStatus: Int) extends AutoCloseable:
    private val registry = HttpServer.create(new InetSocketAddress("localhost", 0), 0)
    private val store = HttpServer.create(new InetSocketAddress("localhost", 0), 0)
    private val seenByStore = new CopyOnWriteArrayList[Option[String]]

    val url: URI = URI.create(s"http://localhost:${registry.getAddress.getPort}")

    registry.createContext("/v2/", exchange => answer(exchange, registryStatus(exchange)))
    store.createContext("/", exchange => answer(exchange, storeRequest(exchange)))
    registry.start()
    store.start()

    def authorizationsSeenByStore: List[Option[String]] = seenByStore.asScala.toList

    private def registryStatus(exchange: HttpExchange): Int =
      if exchange.getRequestHeaders.getFirst("Authorization") != ci.basic then
        exchange.getResponseHeaders.add("WWW-Authenticate", """Basic realm="registry"""")
        401
      else
        exchange.getRequestMethod match
          case "HEAD" => 404
          case "POST" =>
            exchange.getResponseHeaders.add("Location", s"http://localhost:${store.getAddress.getPort}/uploads/1")
            202
          case _ => 201

    private def storeRequest(exchange: HttpExchange): Int =
      seenByStore.add(Option(exchange.getRequestHeaders.getFirst("Authorization")))
      if storeStatus == 401 then exchange.getResponseHeaders.add("WWW-Authenticate", """Basic realm="store"""")
      storeStatus

    private def answer(exchange: HttpExchange, status: Int): Unit =
      exchange.getRequestBody.readAllBytes()
      exchange.sendResponseHeaders(status, -1)
      exchange.close()

    def close(): Unit =
      registry.stop(0)
      store.stop(0)

  test("an upload the registry sends to another host goes there without the credentials"):
    Using.resource(new RegistryWithBlobStore(storeStatus = 201)): servers =>
      val pushed = registry(servers.url, "replay/orders", Some(ci)).push(image, List(commit.text))

      assertEquals(pushed, Right(()))
      assertEquals(servers.authorizationsSeenByStore.distinct, List(None))

  test("another host the registry sends an upload to is not told the credentials when it asks for them"):
    Using.resource(new RegistryWithBlobStore(storeStatus = 401)): servers =>
      val pushed = registry(servers.url, "replay/orders", Some(ci)).push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.Refused("a blob upload", 401)))
      assertEquals(servers.authorizationsSeenByStore, List(None))
