package replay.tool.supervisor

/** What the tool and the engine must agree on to start a replay JVM. The command line is
  * `java … replay.engine.Main replay --socket <path> --image <folder> --handler <name> --lanes <count>`; the bucket
  * comes through the environment, so its keys are on no command line.
  */
object EngineArguments:

  val MainClass = "replay.engine.Main"
  val ReplayMode = "replay"

  /** The Unix domain socket the tool listens on. */
  val Socket = "--socket"

  /** The folder the image was unpacked to: `manifest.json`, `jars/`, `sources/`. */
  val Image = "--image"
  val Handler = "--handler"
  val Lanes = "--lanes"

  /** The variables the tool itself reads its bucket from, written the same way; the timeouts as `<millis>ms`. */
  object Bucket:
    val Endpoint = "BUCKET_ENDPOINT"
    val Region = "BUCKET_REGION"
    val AccessKey = "BUCKET_ACCESS_KEY"
    val SecretKey = "BUCKET_SECRET_KEY"
    val Name = "BUCKET_NAME"
    val Prefix = "BUCKET_PREFIX"
    val PathStyle = "BUCKET_PATH_STYLE"
    val ConnectTimeout = "BUCKET_CONNECT_TIMEOUT"
    val ReadTimeout = "BUCKET_READ_TIMEOUT"
    val CallTimeout = "BUCKET_CALL_TIMEOUT"
