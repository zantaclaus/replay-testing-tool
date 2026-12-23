package replay.tool.supervisor

import replay.tool.settings.{BucketSettings, ReplaySettings}

import java.nio.file.Path

private[supervisor] object JvmCommand:

  /** Recorded runs live in the replay JVM's memory, so it must leave no dump of it and let nothing attach to it. */
  val safetyFlags: List[String] = List(
    "-XX:-HeapDumpOnOutOfMemoryError",
    "-XX:+ExitOnOutOfMemoryError",
    "-XX:+DisableAttachMechanism",
    "-XX:-CreateCoredumpOnCrash",
    "-XX:ErrorFile=/dev/null"
  )

  /** The JDK the tool itself runs on. */
  val java: String = Path.of(System.getProperty("java.home"), "bin", "java").toString

  def of(replay: BoundReplay, settings: ReplaySettings, socket: Path): List[String] =
    List(java, s"-Xmx${settings.jvmHeap.toBytes / 1024}k") ++
      safetyFlags ++
      replay.coverage.map(CoverageAgent.option(settings.jacocoAgent, _)) ++
      List(
        "-cp",
        s"${settings.engineClassPath}/*",
        EngineArguments.MainClass,
        EngineArguments.ReplayMode,
        EngineArguments.Socket,
        socket.toString,
        EngineArguments.Image,
        replay.image.toString,
        EngineArguments.Handler,
        replay.handler,
        EngineArguments.Lanes,
        replay.lanes.toString
      )

  def environment(bucket: BucketSettings): Map[String, String] =
    import EngineArguments.Bucket.*
    Map(
      Endpoint -> bucket.endpoint.toString,
      Region -> bucket.region,
      AccessKey -> bucket.accessKey.value,
      SecretKey -> bucket.secretKey.value,
      Name -> bucket.bucket,
      Prefix -> bucket.prefix,
      PathStyle -> bucket.pathStyle.toString,
      ConnectTimeout -> s"${bucket.connectTimeout.toMillis}ms",
      ReadTimeout -> s"${bucket.readTimeout.toMillis}ms",
      CallTimeout -> s"${bucket.callTimeout.toMillis}ms"
    )
