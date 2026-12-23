package replay.tool.health

import munit.CatsEffectSuite

import java.net.{ServerSocket, URI}
import scala.concurrent.duration.{Duration, DurationInt}
import scala.util.Using

class BucketSpec extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 2.minutes

  private val minio = ResourceSuiteLocalFixture("minio", Minio.emptyBucket)

  override def munitFixtures = List(minio)

  private def closedPort: Int = Using.resource(new ServerSocket(0))(_.getLocalPort)

  test("the probe succeeds on a bucket that is there, even an empty one"):
    Bucket.client(minio()).use(Bucket.probe(_, minio().bucket))

  test("the probe fails on a bucket that is not there"):
    val probed = Bucket.client(minio()).use(Bucket.probe(_, "another-bucket").attempt)

    assertIOBoolean(probed.map(_.isLeft))

  test("the probe fails when nothing answers at the bucket's address"):
    val nowhere = minio().copy(
      endpoint = URI.create(s"http://127.0.0.1:$closedPort"),
      connectTimeout = 1.second,
      readTimeout = 1.second,
      callTimeout = 5.seconds
    )
    val probed = Bucket.client(nowhere).use(Bucket.probe(_, nowhere.bucket).attempt)

    assertIOBoolean(probed.map(_.isLeft))
