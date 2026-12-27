package replay.recording

import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.Secret
import replay.recording.ExportFailure.Transport
import replay.testing.ClosedPort

import scala.concurrent.duration.DurationInt
import scala.util.Using

class UnreachableBucketSpec extends FunSuite:

  private val timeouts =
    BucketTimeouts(connect = 1.second, read = 1.second, total = 5.seconds)

  private def unreachable[A](test: Export => A): A =
    val credentials = BucketCredentials(Secret("any-key"), Secret("any-secret"))
    val client =
      BucketClient(BucketAccess(ClosedPort.address(), "us-east-1", credentials, pathStyle = true, timeouts))
    Using.resource(client)(open => test(new Export(open, "recorded-runs", "task-runs")))

  test("listing an hour from a bucket that does not answer is a transport failure"):
    unreachable: exported =>
      val failure = exported.dataFiles(hour("2026120109")).left.toOption.get

      assert(failure.isInstanceOf[Transport])

  private val anyFile = DataFile(0, "task-runs-20261201-09/part-0.parquet", 1000, eTag = "any")

  test("opening a file in a bucket that does not answer is a transport failure, not an unreadable export"):
    unreachable: exported =>
      val failure = exported.open(anyFile).left.toOption.get

      assert(failure.isInstanceOf[Transport])

  test("downloading a file from a bucket that does not answer is a transport failure"):
    unreachable: exported =>
      val failure = exported.download(anyFile).left.toOption.get

      assert(failure.isInstanceOf[Transport])

  test("a transport failure keeps only the class of what the S3 client threw"):
    unreachable: exported =>
      val failure = exported.dataFiles(hour("2026120109")).left.toOption.get

      assertEquals(failure, Transport("software.amazon.awssdk.core.exception.SdkClientException"))
