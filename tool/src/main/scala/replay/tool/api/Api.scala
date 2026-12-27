package replay.tool.api

import cats.effect.IO
import replay.tool.coverage.SourceText
import replay.tool.health.ServiceReadiness
import replay.tool.images.{Image, ImageList}
import replay.tool.replays.*
import replay.tool.speedtest.{SpeedTest, SpeedTestList, SpeedTestRefusal, SpeedTestStarted, StartSpeedTest}

import java.util.UUID

/** What the routes ask of the rest of the tool, one function per question.
  *
  * @param source
  *   the kept text of a measured file of a replay's image, by the replay's id and the file's path
  * @param image
  *   the image a reference names now, by the reference as it was sent
  * @param started
  *   whether this instance has applied its migrations
  * @param ready
  *   whether this instance's database answers
  * @param alive
  *   whether this instance still works, as far as it can tell; one that does not has to be started again
  */
final case class Api(
    startReplay: StartReplay => IO[Either[StartRefusal, ReplayStarted]],
    replays: ReplayFilter => IO[ReplayList],
    replay: UUID => IO[Option[ReplayDetail]],
    replayExists: UUID => IO[Boolean],
    timings: UUID => IO[Option[ReplayTimings]],
    source: (UUID, String) => IO[Option[SourceText]],
    stopReplay: UUID => IO[Either[StopRefusal, Unit]],
    images: IO[Either[ImageProblem, ImageList]],
    latestImage: IO[Either[ImageProblem, Image]],
    image: String => IO[Either[ImageProblem, Image]],
    startSpeedTest: StartSpeedTest => IO[Either[SpeedTestRefusal, SpeedTestStarted]],
    speedTests: IO[SpeedTestList],
    speedTest: UUID => IO[Option[SpeedTest]],
    serviceReadiness: IO[ServiceReadiness],
    started: IO[Boolean],
    ready: IO[Boolean],
    alive: IO[Boolean]
)
