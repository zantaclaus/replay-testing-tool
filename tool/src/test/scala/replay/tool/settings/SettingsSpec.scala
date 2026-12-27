package replay.tool.settings

import munit.FunSuite
import replay.domain.Secret
import replay.recording.{BucketAccess, BucketCredentials, BucketTimeouts}
import replay.registryauth.Credentials

import java.net.URI
import java.nio.file.Path
import scala.concurrent.duration.DurationInt

class SettingsSpec extends FunSuite:

  private val heap = ByteSize.gigabytes(1)

  /** The variables that have no default: where each dependency is and how to sign in to it. */
  private val required = Map(
    "DATABASE_URL" -> "jdbc:postgresql://db:5432/replay",
    "DATABASE_USER" -> "replay",
    "DATABASE_PASSWORD" -> "database-password",
    "REGISTRY_URL" -> "http://registry:5000",
    "REGISTRY_REPOSITORY" -> "replay/handlers",
    "BUCKET_ENDPOINT" -> "http://minio:9000",
    "BUCKET_ACCESS_KEY" -> "bucket-access-key",
    "BUCKET_SECRET_KEY" -> "bucket-secret-key",
    "BUCKET_NAME" -> "recorded-runs",
    "BUCKET_PREFIX" -> "runs",
    "WAREHOUSE_URL" -> "jdbc:mysql://warehouse:3306/tasks",
    "WAREHOUSE_USER" -> "reader",
    "WAREHOUSE_PASSWORD" -> "warehouse-password"
  )

  /** Every variable that may be left out, set to something else than what leaving it out gives. */
  private val ownVariables = Map(
    "HTTP_PORT" -> "9090",
    "WEB_DIR" -> "/srv/web",
    "DATABASE_POOL_SIZE" -> "20",
    "DATABASE_STATEMENT_TIMEOUT" -> "45s",
    "DATABASE_LOCK_TIMEOUT" -> "800ms",
    "REGISTRY_USER" -> "reader",
    "REGISTRY_PASSWORD" -> "registry-password",
    "REGISTRY_TIMEOUT" -> "7s",
    "BUCKET_REGION" -> "ap-southeast-1",
    "BUCKET_PATH_STYLE" -> "false",
    "BUCKET_CONNECT_TIMEOUT" -> "2s",
    "BUCKET_READ_TIMEOUT" -> "11s",
    "BUCKET_CALL_TIMEOUT" -> "20s",
    "WAREHOUSE_QUERY_TIMEOUT" -> "1h",
    "REPLAY_LANES" -> "16",
    "REPLAY_HOURS_IN_FLIGHT" -> "3",
    "REPLAY_RUN_TIME_LIMIT" -> "12s",
    "REPLAY_MAX_NON_MATCH_RUNS" -> "500",
    "REPLAY_JVM_HEAP" -> "768m",
    "REPLAY_ENGINE_CLASS_PATH" -> "/srv/engine",
    "REPLAY_JACOCO_AGENT" -> "/srv/jacocoagent.jar",
    "REPLAY_JVM_READY_DEADLINE" -> "90s",
    "REPLAY_JVM_READ_DEADLINE" -> "13s",
    "REPLAY_JVM_STOP_DEADLINE" -> "4s",
    "REPLAY_DESCRIBE_DEADLINE" -> "25s",
    "REPLAY_HOUR_ATTEMPTS" -> "5",
    "QUEUE_LEASE" -> "1m",
    "QUEUE_HEARTBEAT" -> "6s",
    "QUEUE_POLL" -> "700ms",
    "QUEUE_RETRY_PAUSE" -> "45s",
    "QUEUE_OUTAGE_LIMIT" -> "3h",
    "IMAGE_CACHE_DIR" -> "/srv/images",
    "IMAGE_CACHE_SIZE" -> "1g",
    "SPEED_TEST_MEMORY_BUDGET" -> "64m",
    "SPEED_TEST_FILES_AT_ONCE" -> "2",
    "REPORT_EXAMPLES_PER_GROUP" -> "25",
    "REPLAY_KEEP_FOR" -> "2160h",
    "BUILD_COMMIT" -> "4b2d512"
  )

  /** The variables that take any text, so that no value of theirs is wrong. */
  private val anyText = Set(
    "DATABASE_USER",
    "DATABASE_PASSWORD",
    "REGISTRY_USER",
    "REGISTRY_PASSWORD",
    "BUCKET_ACCESS_KEY",
    "BUCKET_SECRET_KEY",
    "WAREHOUSE_USER",
    "WAREHOUSE_PASSWORD"
  )

  private def load(changes: (String, String)*) = Settings.load(required ++ changes, heap)

  private def settings(changes: (String, String)*): Settings =
    load(changes*).fold(errors => fail(errors.toList.map(_.message).mkString("; ")), identity)

  private def errors(changes: (String, String)*): List[String] =
    load(changes*).fold(_.toList.map(_.message), _ => Nil)

  test("with only the required variables set, every other setting has its default"):
    val expected = Settings(
      httpPort = 8080,
      webDir = Path.of("/opt/replay/web"),
      DatabaseSettings(
        url = "jdbc:postgresql://db:5432/replay",
        user = "replay",
        password = Secret("database-password"),
        poolSize = 10,
        statementTimeout = 30.seconds,
        lockTimeout = 5.seconds
      ),
      RegistrySettings(
        URI("http://registry:5000"),
        repository = "replay/handlers",
        credentials = None,
        timeout = 30.seconds
      ),
      BucketSettings(
        BucketAccess(
          endpoint = URI("http://minio:9000"),
          region = "us-east-1",
          BucketCredentials(accessKey = Secret("bucket-access-key"), secretKey = Secret("bucket-secret-key")),
          pathStyle = true,
          BucketTimeouts(connect = 5.seconds, read = 30.seconds, total = 1.minute)
        ),
        name = "recorded-runs",
        prefix = "runs"
      ),
      WarehouseSettings(
        url = "jdbc:mysql://warehouse:3306/tasks",
        user = "reader",
        password = Secret("warehouse-password"),
        queryTimeout = 10.minutes
      ),
      ReplaySettings(
        lanes = 4,
        hoursInFlight = 2,
        runTimeLimit = 30.seconds,
        maxNonMatchRuns = 10_000,
        jvmHeap = ByteSize.gigabytes(2),
        engineClassPath = Path.of("/opt/replay/engine"),
        jacocoAgent = Path.of("/opt/replay/jacocoagent.jar"),
        readyDeadline = 1.minute,
        readDeadline = 2.minutes,
        stopDeadline = 10.seconds,
        describeDeadline = 1.minute
      ),
      QueueSettings(
        hourAttempts = 3,
        lease = 30.seconds,
        heartbeat = 10.seconds,
        poll = 2.seconds,
        retryPause = 30.seconds,
        outageLimit = 1.hour
      ),
      ImageCacheSettings(folder = Path.of("/var/cache/replay/images"), size = ByteSize.gigabytes(5)),
      SpeedTestSettings(memoryBudget = ByteSize.megabytes(128), filesAtOnce = 4),
      examplesPerGroup = 100,
      keepReplays = None,
      buildCommit = "unknown"
    )

    assertEquals(settings(), expected)

  test("every setting can be set from its own variable"):
    val expected = Settings(
      httpPort = 9090,
      webDir = Path.of("/srv/web"),
      DatabaseSettings(
        url = "jdbc:postgresql://db:5432/replay",
        user = "replay",
        password = Secret("database-password"),
        poolSize = 20,
        statementTimeout = 45.seconds,
        lockTimeout = 800.millis
      ),
      RegistrySettings(
        URI("http://registry:5000"),
        repository = "replay/handlers",
        credentials = Some(Credentials("reader", "registry-password")),
        timeout = 7.seconds
      ),
      BucketSettings(
        BucketAccess(
          endpoint = URI("http://minio:9000"),
          region = "ap-southeast-1",
          BucketCredentials(accessKey = Secret("bucket-access-key"), secretKey = Secret("bucket-secret-key")),
          pathStyle = false,
          BucketTimeouts(connect = 2.seconds, read = 11.seconds, total = 20.seconds)
        ),
        name = "recorded-runs",
        prefix = "runs"
      ),
      WarehouseSettings(
        url = "jdbc:mysql://warehouse:3306/tasks",
        user = "reader",
        password = Secret("warehouse-password"),
        queryTimeout = 1.hour
      ),
      ReplaySettings(
        lanes = 16,
        hoursInFlight = 3,
        runTimeLimit = 12.seconds,
        maxNonMatchRuns = 500,
        jvmHeap = ByteSize.megabytes(768),
        engineClassPath = Path.of("/srv/engine"),
        jacocoAgent = Path.of("/srv/jacocoagent.jar"),
        readyDeadline = 90.seconds,
        readDeadline = 13.seconds,
        stopDeadline = 4.seconds,
        describeDeadline = 25.seconds
      ),
      QueueSettings(
        hourAttempts = 5,
        lease = 1.minute,
        heartbeat = 6.seconds,
        poll = 700.millis,
        retryPause = 45.seconds,
        outageLimit = 3.hours
      ),
      ImageCacheSettings(folder = Path.of("/srv/images"), size = ByteSize.gigabytes(1)),
      SpeedTestSettings(memoryBudget = ByteSize.megabytes(64), filesAtOnce = 2),
      examplesPerGroup = 25,
      keepReplays = Some(2160.hours),
      buildCommit = "4b2d512"
    )

    assertEquals(settings(ownVariables.toSeq*), expected)

  test("an empty environment reports every variable that has no default"):
    val missing = Settings.load(Map.empty, heap).fold(_.toList.map(_.message), _ => Nil)

    assertEquals(missing.sorted, required.keys.toList.sorted.map(variable => s"$variable is not set"))

  test("a variable that is set to nothing but spaces counts as not set"):
    assertEquals(errors("DATABASE_PASSWORD" -> "  "), List("DATABASE_PASSWORD is not set"))
    assertEquals(settings("REPLAY_LANES" -> "").replay.lanes, 4)

  private val wholeNumbers = List(
    ("HTTP_PORT", 1, 65535),
    ("DATABASE_POOL_SIZE", 2, 100),
    ("REPLAY_LANES", 1, 64),
    ("REPLAY_HOURS_IN_FLIGHT", 1, 8),
    ("REPLAY_MAX_NON_MATCH_RUNS", 1, 1_000_000),
    ("REPLAY_HOUR_ATTEMPTS", 1, 10),
    ("SPEED_TEST_FILES_AT_ONCE", 1, 64),
    ("REPORT_EXAMPLES_PER_GROUP", 1, 1000)
  )

  for (variable, from, to) <- wholeNumbers do
    test(s"$variable must be a whole number from $from to $to"):
      // Large enough that no number in its range is refused for the memory it takes.
      def errors(change: (String, String)) =
        Settings.load(required + change, heap = ByteSize.gigabytes(32)).fold(_.toList.map(_.message), _ => Nil)
      val expected = List(s"$variable must be a whole number from $from to $to")

      assertEquals(errors(variable -> (from - 1).toString), expected)
      assertEquals(errors(variable -> (to + 1).toString), expected)
      assertEquals(errors(variable -> "1.5"), expected)
      assertEquals(errors(variable -> "many"), expected)
      assertEquals(errors(variable -> from.toString), Nil)
      assertEquals(errors(variable -> to.toString), Nil)

  private val durations = List(
    "DATABASE_STATEMENT_TIMEOUT",
    "DATABASE_LOCK_TIMEOUT",
    "REGISTRY_TIMEOUT",
    "BUCKET_CONNECT_TIMEOUT",
    "BUCKET_READ_TIMEOUT",
    "BUCKET_CALL_TIMEOUT",
    "WAREHOUSE_QUERY_TIMEOUT",
    "REPLAY_RUN_TIME_LIMIT",
    "REPLAY_JVM_READY_DEADLINE",
    "REPLAY_JVM_READ_DEADLINE",
    "REPLAY_JVM_STOP_DEADLINE",
    "REPLAY_DESCRIBE_DEADLINE",
    "QUEUE_LEASE",
    "QUEUE_HEARTBEAT",
    "QUEUE_POLL",
    "QUEUE_RETRY_PAUSE",
    "QUEUE_OUTAGE_LIMIT",
    "REPLAY_KEEP_FOR"
  )

  for variable <- durations do
    test(s"$variable must be a duration longer than zero"):
      val expected = List(s"$variable must be a duration longer than zero, such as 500ms, 30s, 5m or 1h")

      assertEquals(errors(variable -> "30"), expected)
      assertEquals(errors(variable -> "0s"), expected)
      assertEquals(errors(variable -> "-5s"), expected)
      assertEquals(errors(variable -> "1 minute"), expected)

  for variable <- durations.filterNot(_ == "REPLAY_KEEP_FOR") do
    test(s"$variable must be a duration of at most a week"):
      val expected = List(s"$variable must be a duration of at most 168h")

      assertEquals(errors(variable -> "169h"), expected)
      assertEquals(errors(variable -> "999999999h"), expected)

  test("replays are kept for at most ten years, or for ever"):
    assertEquals(errors("REPLAY_KEEP_FOR" -> "87601h"), List("REPLAY_KEEP_FOR must be a duration of at most 87600h"))
    assertEquals(settings("REPLAY_KEEP_FOR" -> "87600h").keepReplays, Some(3650.days))

  test("a duration is a whole number of milliseconds, seconds, minutes or hours"):
    def runTimeLimit(text: String) = settings("REPLAY_RUN_TIME_LIMIT" -> text).replay.runTimeLimit

    assertEquals(runTimeLimit("250ms"), 250.millis)
    assertEquals(runTimeLimit("45s"), 45.seconds)
    assertEquals(runTimeLimit("5m"), 5.minutes)
    assertEquals(runTimeLimit("2h"), 2.hours)

  test("a size is a whole number of bytes, or of k, m or g in either case"):
    def cacheSize(text: String) = settings("IMAGE_CACHE_SIZE" -> text).imageCache.size.toBytes

    assertEquals(cacheSize("104857600"), 104_857_600L)
    assertEquals(cacheSize("102400k"), 104_857_600L)
    assertEquals(cacheSize("100m"), 104_857_600L)
    assertEquals(cacheSize("2G"), 2L * 1024 * 1024 * 1024)

  private val sizes = List(
    ("REPLAY_JVM_HEAP", ByteSize.megabytes(256)),
    ("IMAGE_CACHE_SIZE", ByteSize.megabytes(64)),
    ("SPEED_TEST_MEMORY_BUDGET", ByteSize.megabytes(1))
  )

  for (variable, least) <- sizes do
    test(s"$variable must be a size from ${least.toBytes} bytes to a million gigabytes"):
      val expected = List(s"$variable must be a size from ${least.toBytes} bytes to 1048576g, such as 512m or 2g")

      assertEquals(errors(variable -> (least.toBytes - 1).toString), expected)
      assertEquals(errors(variable -> "2 GB"), expected)
      assertEquals(errors(variable -> "lots"), expected)
      assertEquals(errors(variable -> "1048577g"), expected)
      assertEquals(errors(variable -> least.toBytes.toString), Nil)

  test("path style is true or false and nothing else"):
    assertEquals(errors("BUCKET_PATH_STYLE" -> "yes"), List("BUCKET_PATH_STYLE must be true or false"))

  for variable <- List("REGISTRY_URL", "BUCKET_ENDPOINT") do
    test(s"$variable must be an http or https address"):
      val expected = List(s"$variable must be an address that starts with http:// or https://")

      assertEquals(errors(variable -> "registry:5000"), expected)
      assertEquals(errors(variable -> "ftp://registry"), expected)
      assertEquals(errors(variable -> "http://"), expected)
      assertEquals(errors(variable -> "https://registry.example"), Nil)

  test("the database address must be a Postgres JDBC address"):
    val expected = List("DATABASE_URL must be an address that starts with jdbc:postgresql://")

    assertEquals(errors("DATABASE_URL" -> "postgresql://db:5432/replay"), expected)
    assertEquals(errors("DATABASE_URL" -> "jdbc:mysql://db:3306/replay"), expected)
    assertEquals(errors("DATABASE_URL" -> "jdbc:postgresql://"), expected)

  test("the warehouse address must be a MySQL JDBC address"):
    assertEquals(
      errors("WAREHOUSE_URL" -> "jdbc:postgresql://warehouse:5432/tasks"),
      List("WAREHOUSE_URL must be an address that starts with jdbc:mysql://")
    )

  test("a size that would wrap around to a small one is refused, not taken for the small one"):
    assert(errors("IMAGE_CACHE_SIZE" -> "17179869185g").nonEmpty)

  private val addressesWithASignIn = List(
    "DATABASE_URL" -> "jdbc:postgresql://db:5432/replay?user=replay&password=CANARY-1",
    "DATABASE_URL" -> "jdbc:postgresql://db:5432/replay?ssl=true&Password=CANARY-1",
    "WAREHOUSE_URL" -> "jdbc:mysql://reader:CANARY-1@warehouse:3306/tasks",
    "WAREHOUSE_URL" -> "jdbc:mysql://(host=warehouse,user=reader,password=CANARY-1)/tasks"
  )

  for ((variable, address), number) <- addressesWithASignIn.zipWithIndex do
    test(s"$variable must not hold a user or a password (${number + 1})"):
      assertEquals(
        errors(variable -> address),
        List(s"$variable must not hold a user or a password, which have their own variables")
      )

  test("a database address may have parameters that sign nobody in"):
    assertEquals(errors("DATABASE_URL" -> "jdbc:postgresql://db:5432/replay?sslmode=require&ApplicationName=tool"), Nil)

  for variable <- List("WEB_DIR", "REPLAY_ENGINE_CLASS_PATH", "REPLAY_JACOCO_AGENT", "IMAGE_CACHE_DIR") do
    test(s"$variable must be an absolute path"):
      assertEquals(errors(variable -> "relative/folder"), List(s"$variable must be an absolute path"))

  for variable <- List("REGISTRY_REPOSITORY", "BUCKET_REGION", "BUCKET_NAME", "BUCKET_PREFIX", "BUILD_COMMIT") do
    test(s"$variable must be a name with no slash at either end"):
      val expected = List(s"$variable must be a name of letters, digits, . _ - and /")

      assertEquals(errors(variable -> "/runs"), expected)
      assertEquals(errors(variable -> "runs/"), expected)
      assertEquals(errors(variable -> "recorded runs"), expected)
      assertEquals(errors(variable -> "exports/recorded-runs_v2.1"), Nil)

  test("the lease must be at least three heartbeats long"):
    val tooShort = List("QUEUE_LEASE must be at least 3 times QUEUE_HEARTBEAT")

    assertEquals(errors("QUEUE_LEASE" -> "29s", "QUEUE_HEARTBEAT" -> "10s"), tooShort)
    assertEquals(errors("QUEUE_HEARTBEAT" -> "11s"), tooShort)
    assertEquals(errors("QUEUE_LEASE" -> "30s", "QUEUE_HEARTBEAT" -> "10s"), Nil)

  test("the speed test's memory budget must be at most a quarter of the heap of the tool"):
    def budgetErrors(budget: String) =
      Settings
        .load(required + ("SPEED_TEST_MEMORY_BUDGET" -> budget), heap = ByteSize.megabytes(512))
        .fold(_.toList.map(_.message), _ => Nil)

    assertEquals(
      budgetErrors("129m"),
      List("SPEED_TEST_MEMORY_BUDGET must be at most a quarter of the heap of the tool")
    )
    assertEquals(budgetErrors("128m"), Nil)

  test("in a small heap the speed test's memory budget is a quarter of the heap when it is not set"):
    val loaded = Settings.load(required, heap = ByteSize.megabytes(400))

    assertEquals(loaded.map(_.speedTest.memoryBudget), Right(ByteSize.megabytes(100)))

  test("the non-Match runs kept of all hours in flight must fit in half the heap of the tool"):
    def keptRunsErrors(runs: String) =
      Settings
        .load(
          required ++ Map("REPLAY_MAX_NON_MATCH_RUNS" -> runs, "REPLAY_HOURS_IN_FLIGHT" -> "4"),
          heap = ByteSize.megabytes(512)
        )
        .fold(_.toList.map(_.message), _ => Nil)

    assertEquals(
      keptRunsErrors("16385"),
      List(
        "REPLAY_MAX_NON_MATCH_RUNS times REPLAY_HOURS_IN_FLIGHT must fit in half the heap of the tool, at 4 KiB a run"
      )
    )
    assertEquals(keptRunsErrors("16384"), Nil)

  test("an S3 call must end before the replay JVM that waits for it is taken for one that hangs"):
    def callErrors(call: String) = errors(
      "BUCKET_CALL_TIMEOUT" -> call,
      "REPLAY_RUN_TIME_LIMIT" -> "10s",
      "REPLAY_JVM_READ_DEADLINE" -> "20s"
    )

    assertEquals(
      callErrors("30s"),
      List("BUCKET_CALL_TIMEOUT must be shorter than REPLAY_RUN_TIME_LIMIT and REPLAY_JVM_READ_DEADLINE together")
    )
    assertEquals(callErrors("29s"), Nil)

  test("every wrong variable is reported at once, not only the first"):
    val found = errors(
      "HTTP_PORT" -> "http",
      "REPLAY_LANES" -> "65",
      "QUEUE_LEASE" -> "5s",
      "SPEED_TEST_MEMORY_BUDGET" -> "900m",
      "BUCKET_ACCESS_KEY" -> ""
    )

    assertEquals(
      found.sorted,
      List(
        "BUCKET_ACCESS_KEY is not set",
        "HTTP_PORT must be a whole number from 1 to 65535",
        "QUEUE_LEASE must be at least 3 times QUEUE_HEARTBEAT",
        "REPLAY_LANES must be a whole number from 1 to 64",
        "SPEED_TEST_MEMORY_BUDGET must be at most a quarter of the heap of the tool"
      )
    )

  test("an error names its variable and never repeats the value that was wrong"):
    val wrong = "hunter2 is not a valid value"
    val everyVariable = required.keySet ++ ownVariables.keySet

    val found = Settings.load(everyVariable.map(_ -> wrong).toMap, heap).fold(_.toList, _ => Nil)

    assertEquals(found.map(_.variable).toSet, everyVariable -- anyText)
    found.foreach(error => assert(!error.message.contains(wrong), error.variable))
    found.foreach(error => assert(error.message.startsWith(error.variable), error.variable))

  test("the registry's user and password are set together or not at all"):
    assertEquals(errors("REGISTRY_USER" -> "reader"), List("REGISTRY_PASSWORD is not set, and REGISTRY_USER is"))
    assertEquals(
      errors("REGISTRY_PASSWORD" -> "registry-password"),
      List("REGISTRY_USER is not set, and REGISTRY_PASSWORD is")
    )
    assertEquals(errors("REGISTRY_USER" -> "", "REGISTRY_PASSWORD" -> " "), Nil)

  test("a secret does not show its value when it is printed"):
    val loaded = settings("REGISTRY_USER" -> "reader", "REGISTRY_PASSWORD" -> "registry-password")

    assert(!loaded.toString.contains("registry-password"))
    assert(!loaded.toString.contains("database-password"))
    assert(!loaded.toString.contains("bucket-secret-key"))
    assert(!loaded.toString.contains("warehouse-password"))
    assertEquals(loaded.database.password.value, "database-password")
