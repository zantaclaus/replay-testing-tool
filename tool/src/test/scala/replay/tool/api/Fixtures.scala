package replay.tool.api

import cats.effect.IO
import io.circe.parser.parse
import io.circe.{Decoder, Json}
import org.http4s.{HttpApp, Request, Response, Status}

import java.nio.file.{Files, Path}
import scala.concurrent.duration.DurationInt

object Fixtures:

  private val contract = Path.of(sys.props("replay.contract"))

  def sampleText(file: String): String = Files.readString(contract.resolve(file))

  def sample(file: String): Json = parse(sampleText(file)).fold(throw _, identity)

  def sampleAs[A: Decoder](file: String): A = sample(file).as[A].fold(throw _, identity)

  private def notAsked[A]: IO[A] = IO.raiseError(IllegalStateException("not asked in this test"))

  /** An API none of whose functions a test may reach. A test replaces the ones its request asks. */
  val unused: Api = Api(
    startReplay = _ => notAsked,
    replays = _ => notAsked,
    replay = _ => notAsked,
    replayExists = _ => notAsked,
    timings = _ => notAsked,
    source = (_, _) => notAsked,
    stopReplay = _ => notAsked,
    images = notAsked,
    latestImage = notAsked,
    image = _ => notAsked,
    startSpeedTest = _ => notAsked,
    speedTests = notAsked,
    speedTest = _ => notAsked,
    serviceReadiness = notAsked,
    started = notAsked,
    ready = notAsked,
    alive = notAsked
  )

  /** A folder that holds no pages. */
  val noPages: Path = Files.createTempDirectory("no-pages")

  /** @param body none when the response has none */
  final case class Answer(status: Status, body: Option[Json], response: Response[IO])

  def ask(app: HttpApp[IO], request: Request[IO]): IO[Answer] =
    app
      .run(request)
      .flatMap: response =>
        response
          .as[String]
          .map(text => Answer(response.status, parse(text).toOption.filter(_ => text.nonEmpty), response))
      .timeout(10.seconds)
