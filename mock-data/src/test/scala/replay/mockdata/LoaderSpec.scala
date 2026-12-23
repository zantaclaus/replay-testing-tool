package replay.mockdata

import com.dimafeng.testcontainers.lifecycle.and
import com.dimafeng.testcontainers.munit.TestContainersForAll
import com.dimafeng.testcontainers.{MinIOContainer, MySQLContainer}
import io.circe.parser.parse
import munit.FunSuite
import org.testcontainers.utility.DockerImageName
import replay.domain.{Hour, Position}
import replay.mockdata.Fixtures.*
import replay.recording.*
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{CreateBucketRequest, ListObjectsV2Request}

import java.net.URI
import java.nio.file.Files
import java.sql.Connection
import java.time.{Duration, LocalDateTime, ZoneOffset}
import scala.jdk.CollectionConverters.*
import scala.util.Using

class LoaderSpec extends FunSuite with TestContainersForAll:

  override type Containers = MinIOContainer and MySQLContainer

  // minio/minio is no longer on Docker Hub; this is the community fork of it.
  private val minioImage =
    DockerImageName.parse("pgsty/minio:RELEASE.2026-08-04T00-00-00Z").asCompatibleSubstituteFor("minio/minio")

  override def startContainers(): Containers =
    val minio = MinIOContainer.Def(minioImage).start()
    val mysql = MySQLContainer.Def(DockerImageName.parse("mysql:8.4"), databaseName = "warehouse").start()
    Using.resource(client(minio))(_.createBucket(CreateBucketRequest.builder().bucket(bucket).build()))
    minio and mysql

  private val bucket = "recordings"
  private val prefix = "runs"
  private val timeouts =
    BucketTimeouts(connect = Duration.ofSeconds(5), read = Duration.ofSeconds(10), total = Duration.ofSeconds(30))

  /** An afternoon hour is some 350 runs: four files, the full ones of three row groups. */
  private val layout = ExportLayout(rowsPerRowGroup = 40, rowsPerFile = 100)

  private def client(minio: MinIOContainer): S3Client =
    BucketClient(Some(URI.create(minio.s3URL)), "us-east-1", minio.userName, minio.password, pathStyle = true, timeouts)

  /** The bucket and the warehouse of the containers, and a loader that writes to them. */
  private final class Playground(s3: S3Client, connection: Connection):
    private val warehouse = new Warehouse(connection)
    warehouse.createTable()

    def load(hour: Hour, peak: Int = peak, toWarehouse: Boolean = true): PlantedHour =
      val loader =
        new Loader(
          seed,
          peak,
          everyKindOften,
          layout,
          new ExportBucket(s3, bucket, prefix),
          Option.when(toWarehouse)(warehouse)
        )
      loader.load(hour)

    def objectNames(hour: Hour): List[String] =
      val folder = hour.folder(prefix) + "/"
      val listing = ListObjectsV2Request.builder().bucket(bucket).prefix(folder).build()
      s3.listObjectsV2Paginator(listing).contents().asScala.map(_.key.stripPrefix(folder)).toList

    def rowGroupsPerFile(hour: Hour): List[Vector[Long]] =
      val exported = new Export(s3, bucket, prefix)
      exported.dataFiles(hour).toOption.get.map(file => Using.resource(exported.open(file).toOption.get)(_.rowGroups))

    def inBucket(hour: Hour): List[PositionedRun] =
      val exported = new Export(s3, bucket, prefix)
      exported
        .dataFiles(hour)
        .toOption
        .get
        .flatMap: file =>
          Using.resource(exported.open(file).toOption.get)(_.readAll.flatMap(_.toOption.get).toList)

    /** The columns the speed test reads, as the runs they are. */
    def inWarehouse(hour: Hour): List[RecordedRun] =
      val select =
        "SELECT run_id, task_type, state, recorded_at, input, calls, output FROM task_runs WHERE hour = ? ORDER BY recorded_at"
      Using.resource(connection.prepareStatement(select)): statement =>
        statement.setString(1, hour.text)
        val rows = statement.executeQuery()
        Iterator
          .continually(rows)
          .takeWhile(_.next())
          .map: row =>
            RecordedRun(
              row.getString(1),
              row.getString(2),
              row.getString(3),
              row.getObject(4, classOf[LocalDateTime]).toInstant(ZoneOffset.UTC),
              Option(row.getBytes(5)),
              Option(row.getBytes(6)),
              Option(row.getBytes(7))
            )
          .toList

    def personalInWarehouse(hour: Hour): List[String] =
      val select = "SELECT member_id, member_name, member_email, note FROM task_runs WHERE hour = ?"
      Using.resource(connection.prepareStatement(select)): statement =>
        statement.setString(1, hour.text)
        val rows = statement.executeQuery()
        Iterator.continually(rows).takeWhile(_.next()).flatMap(row => (1 to 4).map(row.getString)).toList

  private def withPlayground[A](test: Playground => A): A = withContainers:
    case minio and mysql =>
      Using
        .Manager: use =>
          val connection = use(Warehouse.connect(mysql.jdbcUrl, mysql.username, mysql.password))
          test(new Playground(use(client(minio)), connection))
        .get

  test("an hour is written as numbered files of row groups, and a marker that is not data"):
    withPlayground: playground =>
      val hour = Fixtures.hour("2026120113")

      val planted = playground.load(hour, toWarehouse = false)

      val files = (planted.runs + layout.rowsPerFile - 1) / layout.rowsPerFile
      assertEquals(
        playground.objectNames(hour),
        "_SUCCESS" :: List.tabulate(files.toInt)(index => f"part-$index%05d.parquet")
      )
      val rowGroups = playground.rowGroupsPerFile(hour)
      assertEquals(rowGroups.size, files.toInt)
      assertEquals(rowGroups.head, Vector(40L, 40L, 20L))
      assertEquals(rowGroups.flatten.sum, planted.runs)

  test("the tool's reader reads an hour back from the bucket as the runs that were generated, in their order"):
    withPlayground: playground =>
      val hour = Fixtures.hour("2026120114")

      playground.load(hour, toWarehouse = false)

      val read = playground.inBucket(hour)
      val generated = runsOf(hour).map(_.row.run)
      assertEquals(read.map(found => shown(found.run)), generated.map(shown).toList)
      assertEquals(read.map(_.position).take(101).last, Position(file = 1, row = 0))

  test("the warehouse holds the runs of the bucket: as many, and the same recorded bytes"):
    withPlayground: playground =>
      val hour = Fixtures.hour("2026120115")

      playground.load(hour)

      val inBucket = playground.inBucket(hour).map(_.run)
      val inWarehouse = playground.inWarehouse(hour)
      assertEquals(inWarehouse.size, inBucket.size)
      assertEquals(inWarehouse.map(_.bytes).sum, inBucket.map(_.bytes).sum)
      assertEquals(inWarehouse.map(shown), inBucket.map(shown))

  test("the warehouse holds the personal columns too, under the canary"):
    withPlayground: playground =>
      val hour = Fixtures.hour("2026120116")

      val planted = playground.load(hour)

      val personal = playground.personalInWarehouse(hour)
      assertEquals(personal.size.toLong, planted.runs * 4)
      assert(personal.forall(_.startsWith(Canary.Marker)))

  test("an hour loaded twice is there once, also when the second load is smaller"):
    withPlayground: playground =>
      val hour = Fixtures.hour("2026120117")
      playground.load(hour)

      val smaller = playground.load(hour, peak = 100)

      assert(smaller.runs <= 100)
      assertEquals(playground.objectNames(hour), List("_SUCCESS", "part-00000.parquet"))
      assertEquals(playground.inBucket(hour).size.toLong, smaller.runs)
      assertEquals(playground.inWarehouse(hour).size.toLong, smaller.runs)

  test("loading an hour leaves the other hours as they are"):
    withPlayground: playground =>
      val (one, other) = (Fixtures.hour("2026120118"), Fixtures.hour("2026120119"))
      val first = playground.load(one)

      playground.load(other)

      assertEquals(playground.inBucket(one).size.toLong, first.runs)
      assertEquals(playground.inWarehouse(one).size.toLong, first.runs)

  test("what the loader says it planted is what the hour's runs hold"):
    withPlayground: playground =>
      val hour = Fixtures.hour("2026120120")

      val planted = playground.load(hour, toWarehouse = false)

      assertEquals(planted, runsOf(hour).map(_.planted).foldLeft(PlantedHour.empty(hour))(_ + _))

  test("the command loads every hour of its range and writes the planted file"):
    withContainers:
      case minio and mysql =>
        val plantedFile = Files.createTempFile("planted", ".json")
        val options = Options(
          seed,
          from = Fixtures.hour("2026120200"),
          to = Fixtures.hour("2026120202"),
          peak,
          Mix.default,
          Options.Bucket(URI.create(minio.s3URL), "us-east-1", bucket, prefix, minio.userName, minio.password),
          Some(Options.Warehouse(mysql.jdbcUrl, mysql.username, mysql.password)),
          Some(plantedFile)
        )

        try
          load(options)

          val written = parse(Files.readString(plantedFile)).toTry.get.hcursor
          val hours = written.downField("hours").values.get.toList
          assertEquals(
            hours.map(_.hcursor.get[String]("hour")),
            List("2026120200", "2026120201", "2026120202").map(Right(_))
          )
          Using.resource(client(minio)): s3 =>
            val exported = new Export(s3, bucket, prefix)
            assert(options.from.to(options.to).forall(exported.dataFiles(_).isRight))
        finally Files.delete(plantedFile)
