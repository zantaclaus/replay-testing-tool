package replay.engine

import com.dimafeng.testcontainers.MinIOContainer
import com.dimafeng.testcontainers.munit.TestContainerForAll
import io.circe.parser.decode
import io.circe.syntax.*
import munit.FunSuite
import replay.adapter.AdapterApi
import replay.domain.Fixtures.hour
import replay.domain.{Position, Reason, ReasonKind, RuleKind, VerdictCounts}
import replay.engine.fixture.EngineHarness.{attempt, ends}
import replay.engine.fixture.Values.approved
import replay.engine.fixture.{ChildJvm, EchoHandler, ImageFolder, Runs, ToolSocket}
import replay.protocol.{
  AdapterFault,
  DescribeFailure,
  Described,
  EngineCommand,
  FromEngine,
  HourFailure,
  Protocol,
  StartFailure,
  ToEngine
}
import replay.recording.{Fixtures, MinioImage, RecordedRun}
import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{CreateBucketRequest, PutObjectRequest}

import java.net.URI
import java.nio.file.{Files, Path}
import java.time.Instant
import scala.concurrent.duration.DurationInt
import scala.util.Using

/** The real `Main` in a JVM of its own, reading a real bucket and talking to a socket the test listens on. */
class MainSpec extends FunSuite with TestContainerForAll:

  override val munitTimeout = 5.minutes

  override val containerDef: MinIOContainer.Def = MinIOContainer.Def(MinioImage.name)

  private val bucket = "recorded-runs"
  private val prefix = "task-runs"
  private val exportedHour = "2026120109"
  private lazy val image: Path = ImageFolder.echo(Files.createTempDirectory("image"))

  /** A run of the echo handler. Every tenth differs in its output, lacks its call, or is another handler's. */
  private def run(number: Int): RecordedRun =
    val recordedStock = if number % 10 == 0 then -1 else number
    def request(traceId: String) = s"""{"order":$number,"member":"${Fixtures.Canary}","traceId":"$traceId"}"""
    val call =
      s"""{"service":"ledger","operation":"lookup","request":${request(
          s"recorded-$number"
        )},"response":{"stock":$number}}"""
    RecordedRun(
      runId = s"run-$number",
      taskType = if number % 10 == 2 then "release-order" else "echo",
      state = "DONE",
      recordedAt = Instant.parse("2026-12-01T02:00:00Z"),
      input = Runs.bytes(request(s"new-$number")),
      calls = Runs.bytes(if number % 10 == 1 then "[]" else s"[$call]"),
      output = Runs.bytes(EchoHandler.output(answer = s"""{"stock":$recordedStock}""", onLaneThread = true))
    )

  override def afterContainersStart(minio: MinIOContainer): Unit =
    val client = S3Client
      .builder()
      .endpointOverride(URI.create(minio.s3URL))
      .region(Region.US_EAST_1)
      .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(minio.userName, minio.password)))
      .forcePathStyle(true)
      .build()
    Using.resource(client): open =>
      val _ = open.createBucket(CreateBucketRequest.builder().bucket(bucket).build())
      val folder = hour(exportedHour).folder(prefix)
      for (runs, file) <- Vector.tabulate(300)(run).grouped(150).zipWithIndex do
        val request = PutObjectRequest.builder().bucket(bucket).key(s"$folder/part-$file.parquet").build()
        val _ = open.putObject(request, RequestBody.fromBytes(Fixtures.exportFile(runs, rowsPerRowGroup = 60)))

  private def bucketEnvironment(minio: MinIOContainer): Map[String, String] =
    bucketAt(minio.s3URL, minio.userName, minio.password)

  private def bucketAt(endpoint: String, user: String = "user", password: String = "password"): Map[String, String] =
    Map(
      "BUCKET_ENDPOINT" -> endpoint,
      "BUCKET_REGION" -> "us-east-1",
      "BUCKET_ACCESS_KEY" -> user,
      "BUCKET_SECRET_KEY" -> password,
      "BUCKET_NAME" -> bucket,
      "BUCKET_PREFIX" -> prefix,
      "BUCKET_PATH_STYLE" -> "true",
      "BUCKET_CONNECT_TIMEOUT_MILLIS" -> "5000",
      "BUCKET_READ_TIMEOUT_MILLIS" -> "10000",
      "BUCKET_CALL_TIMEOUT_MILLIS" -> "30000"
    )

  /** A replay JVM on the echo image with 4 lanes, and the socket it connected to. */
  private def withReplayJvm[A](handler: String = "echo", jvmOptions: List[String] = Nil)(
      test: (ToolSocket, ChildJvm) => A
  ): A =
    withContainers(minio => connected(handler, bucketEnvironment(minio), jvmOptions)(test))

  private def connected[A](handler: String, bucket: Map[String, String], jvmOptions: List[String])(
      test: (ToolSocket, ChildJvm) => A
  ): A =
    Using.resource(ToolSocket.listen()): socket =>
      val arguments = EngineCommand.replay(socket.path.toString, image.toString, handler, lanes = 4)
      Using.resource(ChildJvm.start(arguments, bucket, jvmOptions)): jvm =>
        socket.accept(within = 60.seconds)
        test(socket, jvm)

  private def startHour(socket: ToolSocket, hourText: String): List[FromEngine] =
    socket.send(ToEngine.StartHour(attempt(hourText), runTimeLimit = 30.seconds, maxNonMatchRuns = 10_000))
    socket.framesUntil(within = 2.minutes)(ends(attempt(hourText)))

  private val underTheAgent = List(s"-javaagent:${ChildJvm.jacocoAgent}=includes=fixture.*,output=none")

  test("the replay JVM says Ready first, with the versions it speaks"):
    withReplayJvm(): (socket, _) =>
      assertEquals(socket.next(within = 60.seconds), FromEngine.Ready(Protocol.Version, AdapterApi.VERSION))

  test("an hour is read from the bucket and replayed: counts, groups, rule hits and non-Match runs come back"):
    withReplayJvm(): (socket, _) =>
      val frames = startHour(socket, exportedHour)

      val done = frames.collectFirst { case done: FromEngine.HourDone => done }.get
      assertEquals(
        done.counts,
        VerdictCounts(matched = 210, expectedMismatch = 0, mismatch = 60, couldNotReplay = 30, replayErrors = 0)
      )
      assertEquals(
        done.groups.map(group => (group.reason, group.runs, group.first)),
        List(
          (Reason(ReasonKind.Difference, "state:/answer/stock"), 30L, Position(0, 0)),
          (Reason(ReasonKind.UnrecordedCall, "ledger.lookup"), 30L, Position(0, 1)),
          (Reason.taskTypeOutOfScope, 30L, Position(0, 2))
        )
      )
      assertEquals(done.ruleHits.of(approved(RuleKind.Ignore, "call:*.*:request/traceId")), 240L)
      val kept = frames.collect { case FromEngine.NonMatchRuns(_, runs) => runs }.flatten
      assertEquals(kept.map(_.runId), (0 until 300).filter(_ % 10 <= 2).map(number => s"run-$number").toList)
      assertEquals(kept.map(_.position), kept.map(_.position).sorted)

  test("without the JaCoCo agent an hour sends no coverage"):
    withReplayJvm(): (socket, _) =>
      val frames = startHour(socket, exportedHour)

      assertEquals(frames.collect { case coverage: FromEngine.Coverage => coverage }, Nil)
      assertEquals(frames.collectFirst { case done: FromEngine.HourDone => done.coverageChunks }, Some(0))

  test("under the JaCoCo agent an hour sends its execution data after its non-Match runs and before HourDone"):
    withReplayJvm(jvmOptions = underTheAgent): (socket, _) =>
      val frames = startHour(socket, exportedHour)

      val kinds = frames.collect:
        case _: FromEngine.NonMatchRuns => "non-Match runs"
        case _: FromEngine.Coverage => "coverage"
        case _: FromEngine.HourDone => "done"
      assertEquals(kinds.distinct, List("non-Match runs", "coverage", "done"))
      val data = frames.collect { case FromEngine.Coverage(_, chunk) => chunk.bytes }.flatten
      assertEquals(
        frames.collectFirst { case done: FromEngine.HourDone => done.coverageChunks },
        Some(kinds.count(_ == "coverage"))
      )
      assert(
        new String(data.toArray, java.nio.charset.StandardCharsets.ISO_8859_1).contains("fixture/Echo"),
        "no class of the scope was recorded"
      )

  test("no recorded value leaves the replay JVM: not in a frame, and nothing is printed"):
    withReplayJvm(): (socket, jvm) =>
      val frames = startHour(socket, exportedHour)

      val sent = frames.map(_.asJson.noSpaces).mkString
      assert(sent.contains("run-0"), "the run id is the one recorded value that is sent")
      assert(!sent.contains(Fixtures.Canary))
      assert(!sent.contains("recorded-"))
      assertEquals(jvm.output, "")

  test("an hour with no export in the bucket fails as no export, and the next hour is still replayed"):
    withReplayJvm(): (socket, _) =>
      val missing = startHour(socket, "2026120110")
      val next = startHour(socket, exportedHour)

      assertEquals(missing.last, FromEngine.HourFailed(attempt("2026120110"), HourFailure.NoExport, exception = None))
      assertEquals(next.collectFirst { case done: FromEngine.HourDone => done.counts.runs }, Some(300L))

  test("Shutdown ends the replay JVM"):
    withReplayJvm(): (socket, jvm) =>
      socket.send(ToEngine.Shutdown)

      assertEquals(jvm.exitStatus(within = 30.seconds), Some(ExitStatus.Stopped))

  test("the replay JVM halts when its tool hangs up, so it never outlives it"):
    withReplayJvm(): (socket, jvm) =>
      val _ = socket.next(within = 60.seconds)

      socket.hangUp()

      assertEquals(jvm.exitStatus(within = 30.seconds), Some(ExitStatus.ConnectionEnded))

  test("a replay JVM that an exception ends says in its last frame which thread it was and what class was thrown"):
    val noSchemeForTheClientToUse = bucketAt(endpoint = "bucket")

    connected(handler = "echo", noSchemeForTheClientToUse, jvmOptions = Nil): (socket, jvm) =>
      assertEquals(
        socket.next(within = 60.seconds),
        FromEngine.EngineFailed("main", "java.lang.NullPointerException")
      )
      assertEquals(jvm.exitStatus(within = 30.seconds), Some(ExitStatus.Failed))

  test("a handler the image does not hold fails the start, and the JVM waits to be shut down"):
    withReplayJvm(handler = "release-order"): (socket, jvm) =>
      assertEquals(
        socket.next(within = 60.seconds),
        FromEngine.StartFailed(
          StartFailure.AdapterNotLoaded,
          Some(DescribeFailure(AdapterFault.NoAdapter, adapter = None))
        )
      )

      socket.send(ToEngine.Shutdown)

      assertEquals(jvm.exitStatus(within = 30.seconds), Some(ExitStatus.Stopped))

  test("describe writes what the image's adapter says about itself to the file it is given, and prints nothing"):
    val written = Files.createTempDirectory("described").resolve("echo.json")

    Using.resource(ChildJvm.start(EngineCommand.describeImage(image.toString, written.toString, handler = "echo"))):
      jvm =>
        assertEquals(jvm.exitStatus(within = 60.seconds), Some(EngineCommand.NoFault))
        assertEquals(jvm.output, "")

    val described = decode[Described](Files.readString(written)).toOption.get
    assertEquals(described.handlers.map(_.description.handler), List("echo"))
    assertEquals(described.failures, Nil)

  test("describe of a handler the image does not hold writes the fault and exits with the status that says so"):
    val written = Files.createTempDirectory("described").resolve("none.json")
    val arguments = EngineCommand.describeImage(image.toString, written.toString, handler = "release-order")

    Using.resource(ChildJvm.start(arguments)): jvm =>
      assertEquals(jvm.exitStatus(within = 60.seconds), Some(EngineCommand.Faults))

    val described = decode[Described](Files.readString(written)).toOption.get
    assertEquals(described.failures.map(_.fault.word), List("no adapter"))

  test("arguments that are no mode end the JVM with the usage status"):
    Using.resource(ChildJvm.start(List("replay-everything"))): jvm =>
      assertEquals(jvm.exitStatus(within = 60.seconds), Some(Main.UsageError))

  test("describe without a handler ends the JVM with the usage status"):
    val written = Files.createTempDirectory("described").resolve("echo.json")

    Using.resource(ChildJvm.start(List(EngineCommand.Describe, EngineCommand.Image, image.toString, written.toString))):
      jvm => assertEquals(jvm.exitStatus(within = 60.seconds), Some(Main.UsageError))

  test("a replay JVM started without its bucket ends with the usage status and prints nothing"):
    val arguments = EngineCommand.replay("/no/socket", image.toString, handler = "echo", lanes = 4)

    Using.resource(ChildJvm.start(arguments, environment = Map.empty)): jvm =>
      assertEquals(jvm.exitStatus(within = 60.seconds), Some(Main.UsageError))
      assertEquals(jvm.output, "")

  test("a replay JVM started with no lane ends with the usage status and prints nothing"):
    val arguments = EngineCommand.replay("/no/socket", image.toString, handler = "echo", lanes = 0)

    Using.resource(ChildJvm.start(arguments, bucketAt("http://127.0.0.1:9"))): jvm =>
      assertEquals(jvm.exitStatus(within = 60.seconds), Some(Main.UsageError))
      assertEquals(jvm.output, "")
