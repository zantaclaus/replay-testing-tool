package replay.tool.images

import cats.effect.{IO, Resource}
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.Transferable
import org.testcontainers.utility.DockerImageName

import java.net.URI

/** `registry:2` in a container, for as long as the resource is used. */
object RegistryContainer:

  private final class Registry2 extends GenericContainer[Registry2](DockerImageName.parse("registry:2"))

  /** A registry that lets everyone in. */
  val open: Resource[IO, URI] = started(identity, answersWhenUp = 200)

  /** A registry that lets in only the users of the password file.
    *
    * @param htpasswd
    *   the lines `htpasswd -nbB <user> <password>` prints: the registry takes bcrypt only
    */
  def withPasswordFile(htpasswd: String): Resource[IO, URI] =
    started(
      _.withEnv("REGISTRY_AUTH", "htpasswd")
        .withEnv("REGISTRY_AUTH_HTPASSWD_REALM", "Registry Realm")
        .withEnv("REGISTRY_AUTH_HTPASSWD_PATH", "/auth/htpasswd")
        .withCopyToContainer(Transferable.of(htpasswd), "/auth/htpasswd"),
      answersWhenUp = 401
    )

  private def started(configured: Registry2 => Registry2, answersWhenUp: Int): Resource[IO, URI] =
    Resource
      .make(IO.blocking {
        val container =
          configured(Registry2().withExposedPorts(5000)).waitingFor(Wait.forHttp("/v2/").forStatusCode(answersWhenUp))
        container.start()
        container
      })(container => IO.blocking(container.stop()))
      .map(container => URI.create(s"http://${container.getHost}:${container.getMappedPort(5000)}"))
