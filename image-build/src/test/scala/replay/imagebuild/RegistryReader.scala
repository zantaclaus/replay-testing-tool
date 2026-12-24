package replay.imagebuild

import io.circe.Json
import io.circe.parser.parse
import replay.registryauth.Credentials

import java.net.URI
import java.net.http.HttpResponse.BodyHandlers
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.time.Duration

/** Reads a repository back the way the tool will: tags, a manifest by tag, a blob by digest. */
final class RegistryReader(url: URI, repository: String, credentials: Option[Credentials] = None):

  private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

  /** Whether anything was ever pushed to the repository. */
  def holdsRepository: Boolean = send("tags/list").statusCode == 200

  def tags: List[String] =
    json(get("tags/list").body).hcursor.get[List[String]]("tags").toTry.get

  /** The manifest pushed under a tag, as the registry serves it to a reader that takes OCI manifests. */
  def manifest(tag: String): RegistryReader.Manifest =
    val response = get(s"manifests/$tag", "Accept" -> OciImage.ManifestType)
    RegistryReader.Manifest(
      response.headers.firstValue("Docker-Content-Digest").get,
      response.headers.firstValue("Content-Type").get,
      response.body
    )

  def blob(digest: String): Array[Byte] = get(s"blobs/$digest").body

  private def get(path: String, headers: (String, String)*): HttpResponse[Array[Byte]] =
    val response = send(path, headers*)
    assert(response.statusCode == 200, s"GET $path answered ${response.statusCode}")
    response

  private def send(path: String, headers: (String, String)*): HttpResponse[Array[Byte]] =
    val request = HttpRequest.newBuilder(URI.create(s"$url/v2/$repository/$path")).timeout(Duration.ofSeconds(10))
    headers.foreach((name, value) => request.header(name, value))
    credentials.foreach(user => request.header("Authorization", user.basic))
    http.send(request.build(), BodyHandlers.ofByteArray())

  private def json(bytes: Array[Byte]): Json = parse(new String(bytes, "UTF-8")).toTry.get

object RegistryReader:

  final case class Manifest(digest: String, mediaType: String, bytes: Array[Byte]):
    def layerDigests: List[String] =
      val layers = parse(new String(bytes, "UTF-8")).toTry.get.hcursor.downField("layers").values.get
      layers.toList.map(_.hcursor.get[String]("digest").toTry.get)
