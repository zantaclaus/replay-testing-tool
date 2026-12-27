package replay.tool.supervisor

import replay.protocol.EngineCommand
import replay.tool.settings.{BucketSettings, ReplaySettings}

import java.nio.file.Path

/** The command line and the environment of a replay JVM, as [[replay.protocol.EngineCommand]] says the engine reads
  * them.
  */
object JvmCommand:

  /** Recorded runs live in the memory of a JVM that runs image code, so it must leave no dump of it, let nothing attach
    * to it and write no file of its own: without `-XX:-UsePerfData` HotSpot keeps its counters in a file under the
    * temporary folder.
    */
  val safetyFlags: List[String] = List(
    "-XX:-HeapDumpOnOutOfMemoryError",
    "-XX:+ExitOnOutOfMemoryError",
    "-XX:+DisableAttachMechanism",
    "-XX:-CreateCoredumpOnCrash",
    "-XX:ErrorFile=/dev/null",
    "-XX:-UsePerfData"
  )

  /** The JDK the tool itself runs on. */
  val java: String = Path.of(System.getProperty("java.home"), "bin", "java").toString

  /** Every jar of the folder the engine was laid out in. */
  def engineClassPath(settings: ReplaySettings): List[String] = List("-cp", s"${settings.engineClassPath}/*")

  private[supervisor] def of(replay: BoundReplay, settings: ReplaySettings, socket: Path): List[String] =
    List(java, s"-Xmx${settings.jvmHeap.toBytes / 1024}k") ++
      safetyFlags ++
      replay.agentOption.map(option => s"-javaagent:${settings.jacocoAgent}=$option") ++
      engineClassPath(settings) ++
      List(EngineCommand.MainClass) ++
      EngineCommand.replay(socket.toString, replay.image.toString, replay.handler, replay.lanes)

  private[supervisor] def environment(bucket: BucketSettings): Map[String, String] =
    import EngineCommand.Bucket.*
    val access = bucket.access
    Map(
      Endpoint -> access.endpoint.toString,
      Region -> access.region,
      AccessKey -> access.credentials.accessKey.value,
      SecretKey -> access.credentials.secretKey.value,
      Name -> bucket.name,
      Prefix -> bucket.prefix,
      PathStyle -> access.pathStyle.toString,
      ConnectTimeoutMillis -> access.timeouts.connect.toMillis.toString,
      ReadTimeoutMillis -> access.timeouts.read.toMillis.toString,
      CallTimeoutMillis -> access.timeouts.total.toMillis.toString
    )
