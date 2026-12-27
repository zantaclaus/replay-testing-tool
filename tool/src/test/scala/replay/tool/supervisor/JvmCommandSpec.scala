package replay.tool.supervisor

import munit.FunSuite
import replay.domain.Secret
import replay.recording.{BucketAccess, BucketCredentials, BucketTimeouts}
import replay.tool.settings.{BucketSettings, ByteSize, ReplaySettings}

import java.net.URI
import java.nio.file.Path
import scala.concurrent.duration.DurationInt

class JvmCommandSpec extends FunSuite:

  private val settings = ReplaySettings(
    lanes = 4,
    hoursInFlight = 2,
    runTimeLimit = 30.seconds,
    maxNonMatchRuns = 10_000,
    jvmHeap = ByteSize.gigabytes(2),
    engineClassPath = Path.of("/opt/replay/engine"),
    jacocoAgent = Path.of("/opt/replay/jacocoagent.jar"),
    readyDeadline = 1.minute,
    readDeadline = 30.seconds,
    stopDeadline = 10.seconds,
    describeDeadline = 1.minute
  )

  private val bucket = BucketSettings(
    BucketAccess(
      endpoint = URI("http://minio:9000"),
      region = "us-east-1",
      BucketCredentials(accessKey = Secret("bucket-access-key"), secretKey = Secret("bucket-secret-key")),
      pathStyle = true,
      BucketTimeouts(connect = 5.seconds, read = 30.seconds, total = 2.minutes)
    ),
    name = "recorded-runs",
    prefix = "runs"
  )

  private val socket = Path.of("/tmp/replay-1/socket")
  private val withoutCoverage =
    BoundReplay(image = Path.of("/cache/images/abc"), handler = "allocate-order", lanes = 8, agentOption = None)
  private val withCoverage =
    withoutCoverage.copy(agentOption = Some("includes=com.example.allocation.*,excludes=*Spec,output=none"))

  private def command(replay: BoundReplay) = JvmCommand.of(replay, settings, socket)

  test("the replay JVM runs with every data-safety flag"):
    val flags = List(
      "-XX:-HeapDumpOnOutOfMemoryError",
      "-XX:+ExitOnOutOfMemoryError",
      "-XX:+DisableAttachMechanism",
      "-XX:-CreateCoredumpOnCrash",
      "-XX:ErrorFile=/dev/null",
      "-XX:-UsePerfData"
    )

    assertEquals(flags.filterNot(command(withCoverage).contains), Nil)

  test("no flag of the replay JVM turns heap dumps on or says where to write one"):
    val heapDumpFlags = command(withCoverage).filter(_.contains("HeapDump"))

    assertEquals(heapDumpFlags, List("-XX:-HeapDumpOnOutOfMemoryError"))

  test("the heap of the replay JVM is the one set"):
    assert(command(withoutCoverage).contains("-Xmx2097152k"))

  test("the engine is started in replay mode on its own class path, with the socket, image, handler and lanes"):
    assertEquals(
      command(withoutCoverage).dropWhile(_ != "-cp"),
      List(
        "-cp",
        "/opt/replay/engine/*",
        "replay.engine.Main",
        "replay",
        "/tmp/replay-1/socket",
        "/cache/images/abc",
        "allocate-order",
        "8"
      )
    )

  test("with coverage the JVM runs under the JaCoCo agent, with the option it was given"):
    assert(
      command(withCoverage).contains(
        "-javaagent:/opt/replay/jacocoagent.jar=includes=com.example.allocation.*,excludes=*Spec,output=none"
      )
    )

  test("without coverage the JVM runs without an agent"):
    assert(!command(withoutCoverage).exists(_.startsWith("-javaagent")))

  test("the bucket's keys are on no command line"):
    val keys = List("bucket-access-key", "bucket-secret-key")

    assert(!command(withCoverage).exists(argument => keys.exists(argument.contains)))

  test("the bucket reaches the engine through its environment, its timeouts in whole milliseconds"):
    assertEquals(
      JvmCommand.environment(bucket),
      Map(
        "BUCKET_ENDPOINT" -> "http://minio:9000",
        "BUCKET_REGION" -> "us-east-1",
        "BUCKET_ACCESS_KEY" -> "bucket-access-key",
        "BUCKET_SECRET_KEY" -> "bucket-secret-key",
        "BUCKET_NAME" -> "recorded-runs",
        "BUCKET_PREFIX" -> "runs",
        "BUCKET_PATH_STYLE" -> "true",
        "BUCKET_CONNECT_TIMEOUT_MILLIS" -> "5000",
        "BUCKET_READ_TIMEOUT_MILLIS" -> "30000",
        "BUCKET_CALL_TIMEOUT_MILLIS" -> "120000"
      )
    )
