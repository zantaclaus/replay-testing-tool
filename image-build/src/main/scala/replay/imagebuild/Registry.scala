package replay.imagebuild

import replay.registryauth.Credentials

import java.net.http.HttpRequest.{BodyPublisher, BodyPublishers}
import java.net.http.{HttpClient, HttpRequest}
import java.net.{URI, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import scala.jdk.OptionConverters.*
import scala.util.Using

/** One repository of an OCI registry, written to over the registry's HTTP API with no Docker daemon.
  *
  * @param credentials
  *   the user to push as, for a registry that asks who is pushing
  * @param requestTimeout
  *   for each request, the upload of a whole layer included
  */
final class Registry(
    url: URI,
    repository: String,
    credentials: Option[Credentials],
    connectTimeout: Duration,
    requestTimeout: Duration
):

  private val base = s"${url.toString.stripSuffix("/")}/v2/$repository"

  /** Uploads the blobs the registry does not hold yet, then the image manifest under each tag. A tag appears only after
    * everything it names is stored.
    */
  def push(image: BuiltImage, tags: List[String]): Either[PushFailure, Unit] =
    val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build()
    Using.resource(client): http =>
      val registry = new RegistryClient(http, url, repository, credentials, requestTimeout)
      for
        _ <- each(image.config :: image.layers.map(_.blob))(upload(registry, _))
        _ <- each(tags)(tag(registry, image, _))
      yield ()

  /** What a registry answers to a check for a blob it holds. One that keeps its blobs in another store says where, and
    * says so only of a blob it has.
    */
  private val held = Set(200, 302, 307)

  private def upload(registry: RegistryClient, blob: Blob): Either[PushFailure, Unit] =
    val check = HttpRequest.newBuilder(URI.create(s"$base/blobs/${blob.digest.text}")).HEAD()
    val start = HttpRequest.newBuilder(URI.create(s"$base/blobs/uploads/")).POST(BodyPublishers.noBody())
    registry
      .send("a blob check", check, (held + 404).toSeq*)
      .flatMap: checked =>
        if held(checked.statusCode) then Right(())
        else
          for
            started <- registry.send("the start of a blob upload", start, 202)
            location <- started.headers.firstValue("Location").toScala.toRight(PushFailure.NoUploadLocation)
            target = completing(location, blob)
            _ <- registry.send(
              "a blob upload",
              put(target, "application/octet-stream", BodyPublishers.ofFile(blob.file)),
              201
            )
          yield ()

  private def tag(registry: RegistryClient, image: BuiltImage, tag: String): Either[PushFailure, Unit] =
    val manifest =
      put(URI.create(s"$base/manifests/$tag"), OciImage.ManifestType, BodyPublishers.ofByteArray(image.ociManifest))
    registry.send(s"the manifest of tag $tag", manifest, 201).map(_ => ())

  /** The registry says where an upload goes, as a full or a relative address that may carry a query of its own. */
  private def completing(location: String, blob: Blob): URI =
    val upload = url.resolve(location).toString
    val separator = if upload.contains('?') then '&' else '?'
    URI.create(s"$upload${separator}digest=${URLEncoder.encode(blob.digest.text, UTF_8)}")

  private def put(target: URI, contentType: String, body: BodyPublisher): HttpRequest.Builder =
    HttpRequest.newBuilder(target).PUT(body).header("Content-Type", contentType)

  private def each[A](items: List[A])(step: A => Either[PushFailure, Unit]): Either[PushFailure, Unit] =
    items.foldLeft[Either[PushFailure, Unit]](Right(()))((done, item) => done.flatMap(_ => step(item)))
