package replay.tool.api

import io.circe.parser.parse
import io.circe.syntax.*
import io.circe.{Decoder, Encoder, Json}
import munit.FunSuite
import replay.tool.coverage.SourceText
import replay.tool.health.ServiceReadiness
import replay.tool.images.{Image, ImageList}
import replay.tool.replays.*
import replay.tool.report.Coverage
import replay.tool.speedtest.*

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The samples in `contract/` are what the API promises. The pages check the same files against their own schemas, so a
  * codec that reads and writes every sample unchanged cannot drift from what the pages expect.
  */
class ContractSpec extends FunSuite:

  private val folder = Path.of(sys.props("replay.contract"))

  private type ReadAndWrite = Json => Decoder.Result[Json]

  private def as[A: Decoder: Encoder]: ReadAndWrite = _.as[A].map(_.asJson.deepDropNullValues)

  private val samples: Map[String, ReadAndWrite] = Map(
    "replays.start.request.json" -> as[StartReplay],
    "replays.start.request.minimal.json" -> as[StartReplay],
    "replays.start.response.json" -> as[ReplayStarted],
    "replays.list.json" -> as[ReplayList],
    "replay.queued.json" -> as[ReplayDetail],
    "replay.running.json" -> as[ReplayDetail],
    "replay.done-ready.json" -> as[ReplayDetail],
    "replay.done-not-ready.coverage-off.json" -> as[ReplayDetail],
    "replay.failed.json" -> as[ReplayDetail],
    "replay.stopped.json" -> as[ReplayDetail],
    "replay.timings.json" -> as[ReplayTimings],
    "replay.timings.in-flight.json" -> as[ReplayTimings],
    "replay.source.json" -> as[SourceText],
    "images.list.json" -> as[ImageList],
    "images.latest.json" -> as[Image],
    "image.json" -> as[Image],
    "pull-tests.start.request.json" -> as[StartSpeedTest],
    "pull-tests.start.response.json" -> as[SpeedTestStarted],
    "pull-tests.list.json" -> as[SpeedTestList],
    "pull-test.running.json" -> as[SpeedTest],
    "pull-test.done.json" -> as[SpeedTest],
    "pull-test.failed.json" -> as[SpeedTest],
    "service.readiness.json" -> as[ServiceReadiness],
    "error.validation.json" -> as[ApiError],
    "error.not-found.json" -> as[ApiError]
  )

  private def read(file: String): Json =
    parse(Files.readString(folder.resolve(file))).fold(failure => fail(s"$file is not JSON", failure), identity)

  for (file, readAndWrite) <- samples.toList.sortBy(_._1) do
    test(s"$file is read and written back unchanged"):
      val sample = read(file)

      assertEquals(readAndWrite(sample), Right(sample))

  test("every sample in contract/ is checked here"):
    val files = Files.list(folder).iterator.asScala.map(_.getFileName.toString).toSet

    assertEquals(files, samples.keySet)

  test("replay.source.json holds every line the coverage samples name in its file, so a page can show them"):
    val source = read("replay.source.json").as[SourceText].toTry.get
    val linesNamed = samples.keys.toList
      .flatMap(read(_).as[ReplayDetail].toOption)
      .flatMap(_.report)
      .map(_.coverage)
      .collect { case Coverage.Measured(_, _, files, _) => files.filter(_.path == source.path) }
      .flatten
      .flatMap(file => file.gaps.map(_.lines.last) ++ file.coveredLines.map(_.last))

    assert(linesNamed.nonEmpty, s"no coverage sample names ${source.path}")
    assert(linesNamed.max <= source.text.linesIterator.size, s"line ${linesNamed.max} is past the end of the sample")

  test("a field this version does not know is ignored, so an older instance reads a report a newer one stored"):
    val sample = read("replay.done-ready.json")
    val newer = sample.hcursor
      .downField("report")
      .withFocus(_.mapObject(_.add("reviewedBy", Json.fromString("someone"))))
      .top
      .get

    assertEquals(newer.as[ReplayDetail], sample.as[ReplayDetail])
    assert(newer.as[ReplayDetail].isRight)
