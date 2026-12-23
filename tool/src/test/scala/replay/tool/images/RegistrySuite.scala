package replay.tool.images

import cats.effect.{IO, Ref, Resource}
import cats.syntax.all.*
import munit.CatsEffectSuite
import org.http4s.client.Client
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import replay.tool.settings.RegistrySettings

import java.net.URI
import java.util.UUID
import scala.concurrent.duration.{Duration, DurationInt}

/** A suite whose tests share one `registry:2` in a container. Each test takes a repository of its own. */
trait RegistrySuite extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 2.minutes

  private final class RegistryContainer extends GenericContainer[RegistryContainer](DockerImageName.parse("registry:2"))

  private val started: Resource[IO, URI] =
    Resource
      .make(IO.blocking {
        val container = RegistryContainer().withExposedPorts(5000).waitingFor(Wait.forHttp("/v2/"))
        container.start()
        container
      })(container => IO.blocking(container.stop()))
      .map(container => URI.create(s"http://${container.getHost}:${container.getMappedPort(5000)}"))

  private val registry = ResourceSuiteLocalFixture(
    "registry",
    started.mproduct(url => Registry.client(RegistrySettings(url, "any", 10.seconds)))
  )

  override def munitFixtures = List(registry)

  /** One repository of the registry: a pusher to fill it, and a client that notes what it is asked for. */
  final class Repository(val settings: RegistrySettings, requests: Ref[IO, List[String]]):

    private val pusher = RegistryPusher(settings.url, settings.repository)

    private val noting: Client[IO] =
      Client(request =>
        Resource.eval(requests.update(_ :+ request.uri.path.renderString)) >> registry()._2.run(request)
      )

    def push(image: FixtureImage, tags: String*): IO[Unit] = IO.blocking(pusher.push(image, tags*))

    def read(tagsPerPage: Int = 1000): Registry = Registry(noting, settings, tagsPerPage)

    /** The digests of the layers downloaded so far, in order. */
    def downloads: IO[List[String]] = requests.get.map(_.filter(_.contains("/blobs/")).map(_.split('/').last))

  def repository: IO[Repository] =
    IO.ref(List.empty[String])
      .map(Repository(RegistrySettings(registry()._1, s"replay/${UUID.randomUUID()}", 10.seconds), _))
