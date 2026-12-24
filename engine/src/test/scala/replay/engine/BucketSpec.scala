package replay.engine

import munit.FunSuite
import replay.protocol.EngineCommand.Bucket as Variable

class BucketSpec extends FunSuite:

  private val secret = "s3cr3t-of-the-bucket"

  private val complete = Map(
    Variable.Endpoint -> "http://127.0.0.1:9000",
    Variable.Region -> "us-east-1",
    Variable.AccessKey -> "replay",
    Variable.SecretKey -> secret,
    Variable.Name -> "recorded-runs",
    Variable.Prefix -> "task-runs",
    Variable.PathStyle -> "true",
    Variable.ConnectTimeoutMillis -> "5000",
    Variable.ReadTimeoutMillis -> "10000",
    Variable.CallTimeoutMillis -> "30000"
  )

  test("the bucket is read from an environment that holds every variable"):
    assert(Bucket.from(complete).isDefined)

  for variable <- complete.keys.toList.sorted do
    test(s"without $variable there is no bucket"):
      assertEquals(Bucket.from(complete - variable), None)

  test("a timeout that is not a number of milliseconds is no bucket"):
    assertEquals(Bucket.from(complete + (Variable.ReadTimeoutMillis -> "10s")), None)

  test("a path style that is neither true nor false is no bucket"):
    assertEquals(Bucket.from(complete + (Variable.PathStyle -> "yes")), None)

  test("an endpoint that is no address is no bucket"):
    assertEquals(Bucket.from(complete + (Variable.Endpoint -> "not an address")), None)

  test("a bucket does not print its keys"):
    assert(!Bucket.from(complete).toString.contains(secret))
