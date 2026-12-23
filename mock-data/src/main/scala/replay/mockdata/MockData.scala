package replay.mockdata

import io.circe.syntax.*
import replay.recording.{BucketClient, BucketTimeouts}

import java.nio.file.Files
import java.time.Duration
import scala.util.Using

/** Loads mock recorded runs into the playground: the export into the bucket and the same rows into the warehouse. */
@main def loadMockData(arguments: String*): Unit =
  Options.parse(arguments.toList, sys.env) match
    case Left(problem) =>
      Console.err.println(s"$problem\n\n${Options.usage}")
      sys.exit(2)
    case Right(options) => load(options)

private val bucketTimeouts =
  BucketTimeouts(connect = Duration.ofSeconds(5), read = Duration.ofSeconds(30), total = Duration.ofMinutes(2))

private[mockdata] def load(options: Options): Unit =
  val loaded = Using.Manager: use =>
    val bucket = options.bucket
    val client = use(
      BucketClient(
        Some(bucket.endpoint),
        bucket.region,
        bucket.accessKey,
        bucket.secretKey,
        pathStyle = true,
        bucketTimeouts
      )
    )
    val warehouse = options.warehouse.map: settings =>
      new Warehouse(use(Warehouse.connect(settings.url, settings.user, settings.password)))
    warehouse.foreach(_.createTable())
    val loader = new Loader(
      options.seed,
      options.peak,
      options.mix,
      ExportLayout.production,
      new ExportBucket(client, bucket.name, bucket.prefix),
      warehouse
    )
    options.from
      .to(options.to)
      .map: hour =>
        val planted = loader.load(hour)
        println(s"${hour.text}: ${planted.runs} runs")
        planted
  options.planted.foreach: path =>
    val file = PlantedFile(options.seed, options.peak, options.mix, loaded.get)
    Files.writeString(path, file.asJson.spaces2)
