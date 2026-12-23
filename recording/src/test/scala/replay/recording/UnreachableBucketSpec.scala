package replay.recording

import munit.FunSuite
import replay.recording.ExportFailure.Transport
import replay.recording.Fixtures.hour

import java.net.{ServerSocket, URI}
import java.time.Duration
import scala.util.Using

class UnreachableBucketSpec extends FunSuite:

  private val timeouts =
    BucketTimeouts(connect = Duration.ofSeconds(1), read = Duration.ofSeconds(1), total = Duration.ofSeconds(5))

  private def closedPort: Int = Using.resource(new ServerSocket(0))(_.getLocalPort)

  private def unreachable[A](test: Export => A): A =
    val endpoint = URI.create(s"http://127.0.0.1:$closedPort")
    val client = BucketClient(Some(endpoint), "us-east-1", "any-key", "any-secret", pathStyle = true, timeouts)
    Using.resource(client)(open => test(new Export(open, "recorded-runs", "task-runs")))

  test("listing an hour from a bucket that does not answer is a transport failure, which is retryable"):
    unreachable: exported =>
      val failure = exported.dataFiles(hour("2026120109")).left.toOption.get

      assert(failure.isInstanceOf[Transport])
      assert(failure.retryable)

  test("opening a file in a bucket that does not answer is a transport failure, not an unreadable export"):
    unreachable: exported =>
      val failure = exported.open(DataFile(0, "task-runs-20261201-09/part-0.parquet", 1000)).left.toOption.get

      assert(failure.isInstanceOf[Transport])

  test("downloading a file from a bucket that does not answer is a transport failure"):
    unreachable: exported =>
      val failure = exported.download(DataFile(0, "task-runs-20261201-09/part-0.parquet", 1000)).left.toOption.get

      assert(failure.isInstanceOf[Transport])

  test("a transport failure keeps only the class of what the S3 client threw"):
    unreachable: exported =>
      val failure = exported.dataFiles(hour("2026120109")).left.toOption.get

      assertEquals(failure, Transport("software.amazon.awssdk.core.exception.SdkClientException"))
