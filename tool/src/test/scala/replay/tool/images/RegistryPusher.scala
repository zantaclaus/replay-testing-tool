package replay.tool.images

import replay.domain.Digest

import java.net.URI
import java.net.http.HttpRequest.BodyPublishers
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.time.Duration

/** Pushes fixture images to a registry over its HTTP API, the way a CI job would. Blocking. */
final class RegistryPusher(registry: URI, repository: String):

  private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
  private val root = s"$registry/v2/$repository"

  def push(image: FixtureImage, tags: String*): Unit =
    (image.config :: image.layers).foreach(pushBlob)
    tags.foreach: tag =>
      val request = HttpRequest
        .newBuilder(URI.create(s"$root/manifests/$tag"))
        .header("Content-Type", FixtureImage.manifestType)
        .PUT(BodyPublishers.ofByteArray(image.registryManifest()))
      val _ = sent(request, expected = 201)

  private def pushBlob(blob: Array[Byte]): Unit =
    val started = sent(HttpRequest.newBuilder(URI.create(s"$root/blobs/uploads/")).POST(BodyPublishers.noBody()), 202)
    val upload = registry.resolve(started.headers.firstValue("Location").get)
    val separator = if Option(upload.getQuery).isDefined then "&" else "?"
    val finish = URI.create(s"$upload${separator}digest=${Digest.of(blob).text}")
    val _ = sent(HttpRequest.newBuilder(finish).PUT(BodyPublishers.ofByteArray(blob)), expected = 201)

  private def sent(request: HttpRequest.Builder, expected: Int): HttpResponse[String] =
    val response = http.send(request.timeout(Duration.ofSeconds(20)).build(), BodyHandlers.ofString())
    if response.statusCode != expected then
      throw new AssertionError(s"the registry answered ${response.statusCode} where $expected was expected")
    response
