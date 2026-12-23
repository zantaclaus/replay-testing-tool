package replay.imagebuild

import java.io.IOException
import java.net.http.HttpRequest.{BodyPublisher, BodyPublishers}
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.{URI, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import scala.jdk.OptionConverters.*
import scala.util.Using

/** One repository of an OCI registry, written to over the registry's HTTP API with no Docker daemon.
  *
  * @param requestTimeout
  *   for each request, the upload of a whole layer included
  */
final class Registry(url: URI, repository: String, connectTimeout: Duration, requestTimeout: Duration):

  private val base = s"${url.toString.stripSuffix("/")}/v2/$repository"

  /** Uploads the blobs the registry does not hold yet, then the image manifest under each tag. A tag appears only after
    * everything it names is stored.
    */
  def push(image: BuiltImage, tags: List[String]): Either[PushFailure, Unit] =
    val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build()
    Using.resource(client): http =>
      for
        _ <- each(image.config :: image.layers.map(_.blob))(upload(http, _))
        _ <- each(tags)(tag(http, image, _))
      yield ()

  private def upload(http: HttpClient, blob: Blob): Either[PushFailure, Unit] =
    val check = HttpRequest.newBuilder(URI.create(s"$base/blobs/${blob.digest}")).HEAD()
    val start = HttpRequest.newBuilder(URI.create(s"$base/blobs/uploads/")).POST(BodyPublishers.noBody())
    send(http, "a blob check", check, 200, 404).flatMap: checked =>
      if checked.statusCode == 200 then Right(())
      else
        for
          started <- send(http, "the start of a blob upload", start, 202)
          location <- started.headers.firstValue("Location").toScala.toRight(PushFailure.NoUploadLocation)
          target = completing(location, blob)
          _ <- send(
            http,
            "a blob upload",
            put(target, "application/octet-stream", BodyPublishers.ofFile(blob.file)),
            201
          )
        yield ()

  private def tag(http: HttpClient, image: BuiltImage, tag: String): Either[PushFailure, Unit] =
    val manifest =
      put(URI.create(s"$base/manifests/$tag"), OciImage.ManifestType, BodyPublishers.ofByteArray(image.ociManifest))
    send(http, s"the manifest of tag $tag", manifest, 201).map(_ => ())

  /** The registry says where an upload goes, as a full or a relative address that may carry a query of its own. */
  private def completing(location: String, blob: Blob): URI =
    val upload = url.resolve(location).toString
    val separator = if upload.contains('?') then '&' else '?'
    URI.create(s"$upload${separator}digest=${URLEncoder.encode(blob.digest, UTF_8)}")

  private def put(target: URI, contentType: String, body: BodyPublisher): HttpRequest.Builder =
    HttpRequest.newBuilder(target).PUT(body).header("Content-Type", contentType)

  private def send(
      http: HttpClient,
      step: String,
      request: HttpRequest.Builder,
      expected: Int*
  ): Either[PushFailure, HttpResponse[Void]] =
    try
      val response = http.send(request.timeout(requestTimeout).build(), BodyHandlers.discarding())
      Either.cond(expected.contains(response.statusCode), response, PushFailure.Refused(step, response.statusCode))
    catch case error: IOException => Left(PushFailure.Unreachable(step, error.getClass.getName))

  private def each[A](items: List[A])(step: A => Either[PushFailure, Unit]): Either[PushFailure, Unit] =
    items.foldLeft[Either[PushFailure, Unit]](Right(()))((done, item) => done.flatMap(_ => step(item)))
