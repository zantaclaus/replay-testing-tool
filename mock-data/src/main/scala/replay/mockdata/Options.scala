package replay.mockdata

import replay.domain.{Hour, Secret}
import replay.recording.{BucketAccess, BucketCredentials, BucketTimeouts}

import java.net.URI
import java.nio.file.Path
import scala.concurrent.duration.DurationInt
import scala.util.Try

/** What the loader was asked to do. Secrets come from the environment, never from the command line. */
private[mockdata] final case class Options(
    seed: Long,
    from: Hour,
    to: Hour,
    peak: Int,
    mix: Mix,
    bucket: Options.Bucket,
    warehouse: Option[Options.Warehouse],
    planted: Option[Path]
)

private[mockdata] object Options:

  final case class Bucket(access: BucketAccess, name: String, prefix: String)

  final case class Warehouse(url: String, user: String, password: Secret)

  private[mockdata] val bucketTimeouts = BucketTimeouts(connect = 5.seconds, read = 30.seconds, total = 2.minutes)

  val BucketAccessKey = "MOCK_DATA_BUCKET_ACCESS_KEY"
  val BucketSecretKey = "MOCK_DATA_BUCKET_SECRET_KEY"
  val WarehousePassword = "MOCK_DATA_WAREHOUSE_PASSWORD"

  private val rateDefaults = RunKind.planted.map(kind => s"${kind.word}=${kind.defaultRate}").mkString(", ")

  val usage: String =
    s"""Options:
       |  --from <yyyyMMddHH>          the first hour to load (Asia/Bangkok)
       |  --to <yyyyMMddHH>            the last hour to load; default: the first
       |  --seed <number>              default 1
       |  --peak <runs>                runs in the busiest hour of a day, 1 to ${Volume.MaxPeak}; default ${Volume.MaxPeak}
       |  --rate <kind>=<share>        share of the runs of an hour after 05; may be repeated. Kinds and defaults:
       |                               $rateDefaults
       |  --bucket-endpoint <url>      the S3 endpoint, addressed path-style
       |  --bucket-region <name>       default us-east-1
       |  --bucket-name <name>
       |  --bucket-prefix <text>       an hour is written under <prefix>-<yyyyMMdd>-<HH>/
       |  --warehouse-url <jdbc url>   jdbc:mysql://host:port/database
       |  --warehouse-user <name>
       |  --skip-warehouse             write the bucket only
       |  --planted <path>             where to write what was planted and what each replay will report
       |Environment:
       |  $BucketAccessKey, $BucketSecretKey   a bucket user that may write
       |  $WarehousePassword                         unless --skip-warehouse""".stripMargin

  private val SkipWarehouse = "--skip-warehouse"
  private val Rate = "--rate"
  private val takingAValue = Set(
    "--from",
    "--to",
    "--seed",
    "--peak",
    Rate,
    "--bucket-endpoint",
    "--bucket-region",
    "--bucket-name",
    "--bucket-prefix",
    "--warehouse-url",
    "--warehouse-user",
    "--planted"
  )

  /** The options, or what is wrong with the first argument or variable that is wrong. */
  def parse(arguments: List[String], environment: Map[String, String]): Either[String, Options] =
    def secret(name: String) =
      environment.get(name).map(Secret(_)).toRight(s"the environment variable $name is required")
    for
      named <- Arguments.of(arguments)
      from <- named.required("--from").flatMap(hour("--from"))
      to <- named.last("--to").fold(Right(from))(hour("--to"))
      _ <- Either.cond(Ordering[Hour].lteq(from, to), (), "--from is after --to")
      seed <- named.last("--seed").fold(Right(1L))(_.toLongOption.toRight("--seed is not a number"))
      peak <- named.last("--peak").fold(Right(Volume.MaxPeak))(peak)
      mix <- mix(named.all(Rate))
      endpoint <- named.required("--bucket-endpoint").flatMap(endpoint)
      bucketName <- named.required("--bucket-name")
      prefix <- named.required("--bucket-prefix")
      accessKey <- secret(BucketAccessKey)
      secretKey <- secret(BucketSecretKey)
      region = named.last("--bucket-region").getOrElse("us-east-1")
      credentials = BucketCredentials(accessKey, secretKey)
      warehouse <-
        if named.has(SkipWarehouse) then Right(None)
        else
          for
            url <- named.required("--warehouse-url")
            user <- named.required("--warehouse-user")
            password <- secret(WarehousePassword)
          yield Some(Warehouse(url, user, password))
    yield Options(
      seed,
      from,
      to,
      peak,
      mix,
      Bucket(BucketAccess(endpoint, region, credentials, pathStyle = true, bucketTimeouts), bucketName, prefix),
      warehouse,
      named.last("--planted").map(Path.of(_))
    )

  /** The values given for each option, in the order named. */
  private final class Arguments(values: Map[String, List[String]]):
    def has(flag: String): Boolean = values.contains(flag)
    def all(name: String): List[String] = values.getOrElse(name, Nil)

    /** An option given twice keeps its last value, so a script can put its defaults first. */
    def last(name: String): Option[String] = all(name).lastOption
    def required(name: String): Either[String, String] = last(name).toRight(s"$name is required")

  private object Arguments:
    def of(arguments: List[String]): Either[String, Arguments] = valuesOf(arguments).map(new Arguments(_))

    private def valuesOf(arguments: List[String]): Either[String, Map[String, List[String]]] = arguments match
      case Nil => Right(Map.empty)
      case SkipWarehouse :: rest => valuesOf(rest).map(_.updated(SkipWarehouse, Nil))
      case name :: value :: rest if takingAValue(name) =>
        valuesOf(rest).map(_.updatedWith(name)(later => Some(value :: later.getOrElse(Nil))))
      case name :: Nil if takingAValue(name) => Left(s"$name needs a value")
      case unknown :: _ => Left(s"unknown option $unknown")

  private def endpoint(text: String): Either[String, URI] =
    Try(URI.create(text)).toOption.filter(_.isAbsolute).toRight("--bucket-endpoint is not a URL")

  private def hour(name: String)(text: String): Either[String, Hour] =
    Hour.parse(text).toRight(s"$name is not an hour (yyyyMMddHH)")

  private def peak(text: String): Either[String, Int] =
    text.toIntOption
      .filter(runs => runs >= 1 && runs <= Volume.MaxPeak)
      .toRight(s"--peak is not 1 to ${Volume.MaxPeak}")

  private def mix(rates: List[String]): Either[String, Mix] =
    val kinds = RunKind.planted.map(kind => kind.word -> kind).toMap
    val parsed = rates.map: rate =>
      rate.split("=", 2) match
        case Array(word, share) => kinds.get(word).zip(share.toDoubleOption)
        case _ => None
    Option
      .when(parsed.forall(_.isDefined))(parsed.flatten.toMap)
      .flatMap(Mix.of)
      .toRight(s"$Rate takes <kind>=<share>, with shares that add up to at most 1")
