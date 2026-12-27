package replay.tool.images

import cats.effect.IO
import org.http4s.client.Client
import org.http4s.{HttpApp, Response, Status}
import replay.domain.Digest
import replay.tool.settings.RegistrySettings

import java.net.URI
import scala.concurrent.duration.DurationInt

/** A registry that is a table of answers by path, for the answers a real one cannot be made to give. */
object FakeRegistry:

  val settings: RegistrySettings =
    RegistrySettings(URI.create("http://registry.test"), "replay/handler", credentials = None, 1.second)

  private val root = "/v2/replay/handler"

  def answering(answers: Map[String, IO[Response[IO]]]): Registry =
    Registry(Client.fromHttpApp(app(answers)), settings)

  def app(answers: Map[String, IO[Response[IO]]]): HttpApp[IO] = HttpApp[IO]: request =>
    answers.getOrElse(request.uri.path.renderString.stripPrefix(root), IO.pure(Response(Status.NotFound)))

  def ok(body: Array[Byte]): IO[Response[IO]] = IO.pure(Response[IO](Status.Ok).withEntity(body))

  def tags(tags: String*): (String, IO[Response[IO]]) =
    "/tags/list" -> ok(tags.map(tag => s""""$tag"""").mkString("""{"tags":[""", ",", "]}").getBytes)

  /** The answers that serve an image under a tag and under its digest. `layers` are sent in place of the image's own,
    * under the digests of the image's own.
    */
  def serving(
      image: FixtureImage,
      tag: String,
      layers: Option[List[Array[Byte]]] = None
  ): Map[String, IO[Response[IO]]] =
    val manifests = List(tag, image.digest.text).map(name => s"/manifests/$name" -> ok(image.registryManifest()))
    val blobs = image.layers
      .zip(layers.getOrElse(image.layers))
      .map: (own, sent) =>
        s"/blobs/${Digest.of(own).text}" -> ok(sent)
    (manifests ++ blobs).toMap
