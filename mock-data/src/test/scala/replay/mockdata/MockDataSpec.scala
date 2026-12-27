package replay.mockdata

import munit.FunSuite
import replay.domain.Fixtures.hour
import replay.domain.Secret
import replay.recording.{BucketAccess, BucketCredentials}
import replay.testing.ClosedPort
import software.amazon.awssdk.core.exception.SdkClientException

class MockDataSpec extends FunSuite:

  test("a load that cannot reach the bucket fails, also when no planted file was asked for"):
    val nowhere = Options.Bucket(
      BucketAccess(
        ClosedPort.address(),
        "us-east-1",
        BucketCredentials(Secret("writer"), Secret("secret")),
        pathStyle = true,
        Options.bucketTimeouts
      ),
      "recordings",
      "runs"
    )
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

    intercept[SdkClientException](load(options))
