package replay.mockdata

import munit.FunSuite
import replay.mockdata.Fixtures.hour

import java.net.{ServerSocket, URI}
import scala.util.Using

class MockDataSpec extends FunSuite:

  test("a load that cannot reach the bucket fails, also when no planted file was asked for"):
    val unusedPort = Using.resource(new ServerSocket(0))(_.getLocalPort)
    val nowhere =
      Options.Bucket(URI.create(s"http://localhost:$unusedPort"), "us-east-1", "recordings", "runs", "writer", "secret")
    val options = Options(
      seed = 1,
      from = hour("2026120100"),
      to = hour("2026120100"),
      peak = 100,
      mix = Mix.default,
      bucket = nowhere,
      warehouse = None,
      planted = None
    )

    intercept[Exception](load(options))
