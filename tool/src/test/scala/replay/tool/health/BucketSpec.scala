package replay.tool.health

import munit.CatsEffectSuite
import replay.recording.BucketTimeouts
import replay.testing.ClosedPort

import scala.concurrent.duration.{Duration, DurationInt}

class BucketSpec extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 2.minutes

  private val minio = ResourceSuiteLocalFixture("minio", Minio.emptyBucket)

  override def munitFixtures = List(minio)

  test("the probe succeeds on a bucket that is there, even an empty one"):
    Bucket.client(minio()).use(Bucket.probe(_, minio().name))

  test("the probe fails on a bucket that is not there"):
    val probed = Bucket.client(minio()).use(Bucket.probe(_, "another-bucket").attempt)

    assertIOBoolean(probed.map(_.isLeft))

  test("the probe fails when nothing answers at the bucket's address"):
    val access = minio().access.copy(
      endpoint = ClosedPort.address(),
      timeouts = BucketTimeouts(connect = 1.second, read = 1.second, total = 5.seconds)
    )
    val nowhere = minio().copy(access = access)
    val probed = Bucket.client(nowhere).use(Bucket.probe(_, nowhere.name).attempt)

    assertIOBoolean(probed.map(_.isLeft))
