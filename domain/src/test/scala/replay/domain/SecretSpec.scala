package replay.domain

import munit.FunSuite

class SecretSpec extends FunSuite:

  test("a secret does not print, nor does a value that holds one"):
    val secret = Secret("CANARY-7f3a")

    assert(!Some(secret).toString.contains("CANARY"))
