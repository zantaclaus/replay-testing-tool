package replay.imagebuild

import com.sun.net.httpserver.{HttpExchange, HttpServer}
import munit.FunSuite
import replay.imagebuild.Fixtures.*
import replay.testing.ClosedPort

import java.net.{InetSocketAddress, URI}
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import scala.jdk.CollectionConverters.*
import scala.util.Using

class PushFailureSpec extends FunSuite:

  private lazy val image: BuiltImage = ImageBuild.image(build(List(ordersJar())), BuiltAt, newFolder()).toOption.get

  /** A registry that answers every request the way `answer` says, and remembers what it was asked. */
  private final class FakeRegistry(answer: HttpExchange => Unit) extends AutoCloseable:
    private val server = HttpServer.create(new InetSocketAddress("localhost", 0), 0)
    private val seen = new CopyOnWriteArrayList[String]

    server.createContext(
      "/",
      exchange =>
        seen.add(s"${exchange.getRequestMethod} ${exchange.getRequestURI.getPath}")
        answer(exchange)
    )
    server.start()

    def asked: List[String] = seen.asScala.toList

    def registry(requestTimeout: Duration = Duration.ofSeconds(10)): Registry =
      new Registry(
        URI.create(s"http://localhost:${server.getAddress.getPort}"),
        "replay/orders",
        credentials = None,
        Duration.ofSeconds(5),
        requestTimeout
      )

    def close(): Unit = server.stop(0)

  private def status(code: Int)(exchange: HttpExchange): Unit =
    exchange.sendResponseHeaders(code, -1)
    exchange.close()

  test("a registry that answers with an error fails the push at that step, with the status"):
    Using.resource(new FakeRegistry(status(500))): fake =>
      assertEquals(fake.registry().push(image, List(commit.text)), Left(PushFailure.Refused("a blob check", 500)))

  test("a registry that refuses an upload gets no manifest, so no tag names a missing blob"):
    val refusingUploads =
      (exchange: HttpExchange) => status(if exchange.getRequestMethod == "HEAD" then 404 else 403)(exchange)

    Using.resource(new FakeRegistry(refusingUploads)): fake =>
      val pushed = fake.registry().push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.Refused("the start of a blob upload", 403)))
      assertEquals(fake.asked.filter(_.contains("/manifests/")), Nil)

  for held <- List(200, 302, 307) do
    test(s"a registry that answers $held to a blob check holds the blob, and is sent only the manifest, once per tag"):
      val holdingBlobs =
        (exchange: HttpExchange) => status(if exchange.getRequestMethod == "HEAD" then held else 201)(exchange)

      Using.resource(new FakeRegistry(holdingBlobs)): fake =>
        val pushed = fake.registry().push(image, List(commit.text, "PR-7"))

        assertEquals(pushed, Right(()))
        assertEquals(
          fake.asked.filterNot(_.startsWith("HEAD ")),
          List(s"PUT /v2/replay/orders/manifests/${commit.text}", "PUT /v2/replay/orders/manifests/PR-7")
        )

  test("a registry that does not answer in time fails the push; nothing waits for it for ever"):
    Using.resource(new FakeRegistry(_ => ())): silent =>
      val pushed = silent.registry(requestTimeout = Duration.ofMillis(300)).push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.Unreachable("a blob check", "java.net.http.HttpTimeoutException")))

  test("a registry that is not there fails the push"):
    val registry =
      new Registry(
        ClosedPort.address(),
        "replay/orders",
        credentials = None,
        Duration.ofSeconds(5),
        Duration.ofSeconds(5)
      )

    assertEquals(
      registry.push(image, List(commit.text)),
      Left(PushFailure.Unreachable("a blob check", "java.net.ConnectException"))
    )

  test("a registry that asks who is pushing fails the push when no credentials were given, naming the variables"):
    Using.resource(new FakeRegistry(status(401))): fake =>
      val pushed = fake.registry().push(image, List(commit.text))

      assertEquals(pushed, Left(PushFailure.CredentialsNeeded("a blob check")))
      assertEquals(
        pushed.left.map(_.message),
        Left("the registry asks who is pushing at a blob check: set REGISTRY_USER and REGISTRY_PASSWORD")
      )

  test("a failure says in one line what the registry did"):
    assertEquals(PushFailure.Refused("a blob upload", 507).message, "the registry answered 507 to a blob upload")
    assertEquals(
      PushFailure.Unreachable("a blob check", "java.net.ConnectException").message,
      "the registry did not answer a blob check: java.net.ConnectException"
    )
