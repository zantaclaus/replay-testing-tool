package replay.mockdata

import io.circe.syntax.*
import replay.recording.BucketClient

import java.nio.file.Files
import scala.util.Using

/** Loads mock recorded runs into the playground: the export into the bucket and the same rows into the warehouse. */
@main def loadMockData(arguments: String*): Unit =
  Options.parse(arguments.toList, sys.env) match
    case Left(problem) =>
      Console.err.println(s"$problem\n\n${Options.usage}")
      sys.exit(2)
    case Right(options) => load(options)

private[mockdata] def load(options: Options): Unit =
  val loaded = Using.Manager: use =>
    val bucket = options.bucket
    val client = use(BucketClient(bucket.access))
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
  val file = PlantedFile(options.seed, options.peak, options.mix, loaded.get)
  options.planted.foreach(Files.writeString(_, file.asJson.spaces2))
