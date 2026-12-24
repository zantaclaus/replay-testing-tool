package replay.protocol

/** How the tool starts the engine: the main class, its arguments in order, and the variables the replay JVM reads its
  * bucket from. The engine's `Main` reads what the tool writes with these, so the two cannot drift.
  *
  * {{{
  * replay <socket> <image folder> <handler> <lanes>
  * describe image <image folder> <output file> [handler]
  * describe class-path <class path> <output file> [handler]
  * }}}
  *
  * `describe` writes a [[Described]] as JSON to the output file.
  */
object EngineCommand:

  val MainClass = "replay.engine.Main"

  val Replay = "replay"
  val Describe = "describe"

  /** What `describe` reads: an unpacked image, or the class path of a build. */
  val Image = "image"
  val ClassPath = "class-path"

  /** @param socket
    *   the Unix domain socket the tool listens on
    * @param imageFolder
    *   where the image was unpacked: `manifest.json`, `jars/`, `sources/`
    */
  def replay(socket: String, imageFolder: String, handler: String, lanes: Int): List[String] =
    List(Replay, socket, imageFolder, handler, lanes.toString)

  def describeImage(imageFolder: String, outputFile: String, handler: String): List[String] =
    List(Describe, Image, imageFolder, outputFile, handler)

  /** The bucket of recorded runs. It comes through the environment because arguments show in the process list and two
    * of these are secrets. Every variable is required; the three timeouts are whole milliseconds.
    */
  object Bucket:
    val Endpoint = "BUCKET_ENDPOINT"
    val Region = "BUCKET_REGION"
    val AccessKey = "BUCKET_ACCESS_KEY"
    val SecretKey = "BUCKET_SECRET_KEY"
    val Name = "BUCKET_NAME"
    val Prefix = "BUCKET_PREFIX"
    val PathStyle = "BUCKET_PATH_STYLE"
    val ConnectTimeoutMillis = "BUCKET_CONNECT_TIMEOUT_MILLIS"
    val ReadTimeoutMillis = "BUCKET_READ_TIMEOUT_MILLIS"
    val CallTimeoutMillis = "BUCKET_CALL_TIMEOUT_MILLIS"
