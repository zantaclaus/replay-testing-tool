package replay.mockdata

import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.Secret
import replay.recording.{BucketAccess, BucketCredentials}

import java.net.URI
import java.nio.file.Path

class OptionsSpec extends FunSuite:

  private val environment = Map(
    Options.BucketAccessKey -> "writer",
    Options.BucketSecretKey -> "writer-secret",
    Options.WarehousePassword -> "loader-secret"
  )

  private val bucket =
    List("--bucket-endpoint", "http://localhost:9000", "--bucket-name", "recordings", "--bucket-prefix", "runs")
  private val warehouse = List("--warehouse-url", "jdbc:mysql://localhost:3306/warehouse", "--warehouse-user", "loader")
  private val oneHour = List("--from", "2026120100") ++ bucket ++ warehouse

  private def parse(arguments: List[String], environment: Map[String, String] = environment) =
    Options.parse(arguments, environment)

  test("one hour, a bucket and a warehouse are enough; the rest has defaults"):
    assertEquals(
      parse(oneHour),
      Right(
        Options(
          seed = 1,
          from = hour("2026120100"),
          to = hour("2026120100"),
          peak = 50_000,
          mix = Mix.default,
          bucket = Options.Bucket(
            BucketAccess(
              URI.create("http://localhost:9000"),
              "us-east-1",
              BucketCredentials(accessKey = Secret("writer"), secretKey = Secret("writer-secret")),
              pathStyle = true,
              Options.bucketTimeouts
            ),
            name = "recordings",
            prefix = "runs"
          ),
          warehouse =
            Some(Options.Warehouse("jdbc:mysql://localhost:3306/warehouse", "loader", Secret("loader-secret"))),
          planted = None
        )
      )
    )

  test("every option can be given"):
    val all = oneHour ++ List("--to", "2026120323", "--seed", "7", "--peak", "2000", "--planted", "planted.json")

    val options = parse(all).toOption.get

    assertEquals(options.to, hour("2026120323"))
    assertEquals(options.seed, 7L)
    assertEquals(options.peak, 2000)
    assertEquals(options.planted, Some(Path.of("planted.json")))

  test("an option given twice keeps its last value, so a script can put its defaults first"):
    assertEquals(parse(oneHour ++ List("--from", "2026120207")).map(_.from), Right(hour("2026120207")))

  test("rates replace the default ones, kind by kind"):
    val options = parse(oneHour ++ List("--rate", "dropped-call=0.1", "--rate", "release-order=0")).toOption.get

    assertEquals(options.mix.rates(RunKind.DroppedCall), 0.1)
    assertEquals(options.mix.rates(RunKind.ReleaseOrder), 0.0)
    assertEquals(options.mix.rates(RunKind.UnknownState), RunKind.UnknownState.defaultRate)

  test("the warehouse can be skipped, and then needs no settings"):
    val options =
      parse(List("--from", "2026120100", "--skip-warehouse") ++ bucket, environment - Options.WarehousePassword)

    assertEquals(options.map(_.warehouse), Right(None))

  for (name, arguments, problem) <- List(
      ("no first hour", bucket ++ warehouse, "--from is required"),
      ("an hour that is none", "--from" :: "2026123124x" :: bucket ++ warehouse, "--from is not an hour (yyyyMMddHH)"),
      ("a last hour before the first", oneHour ++ List("--to", "2026113023"), "--from is after --to"),
      ("a peak over 50,000", oneHour ++ List("--peak", "50001"), "--peak is not 1 to 50000"),
      ("a seed that is no number", oneHour ++ List("--seed", "lucky"), "--seed is not a number"),
      (
        "an unknown kind",
        oneHour ++ List("--rate", "typo=0.1"),
        "--rate takes <kind>=<share>, with shares that add up to at most 1"
      ),
      (
        "rates over 1 in all",
        oneHour ++ List("--rate", "dropped-call=0.99"),
        "--rate takes <kind>=<share>, with shares that add up to at most 1"
      ),
      ("no bucket", List("--from", "2026120100") ++ warehouse, "--bucket-endpoint is required"),
      ("no warehouse", List("--from", "2026120100") ++ bucket, "--warehouse-url is required"),
      ("an option without its value", oneHour ++ List("--seed"), "--seed needs a value"),
      ("an option that does not exist", oneHour ++ List("--force", "yes"), "unknown option --force")
    )
  do
    test(s"$name is refused"):
      assertEquals(parse(arguments), Left(problem))

  test("the options do not print the secrets"):
    val printed = parse(oneHour).toString

    assertEquals(environment.values.toList.filter(_.endsWith("-secret")).filter(printed.contains), Nil)

  test("a missing secret is refused by the name of its variable"):
    assertEquals(
      parse(oneHour, environment - Options.BucketSecretKey),
      Left("the environment variable MOCK_DATA_BUCKET_SECRET_KEY is required")
    )
    assertEquals(
      parse(oneHour, environment - Options.WarehousePassword),
      Left("the environment variable MOCK_DATA_WAREHOUSE_PASSWORD is required")
    )
