package replay.engine.image

import munit.FunSuite

class CoverageDumpSpec extends FunSuite:

  test("a JVM that does not run under the JaCoCo agent has no coverage data"):
    assertEquals(CoverageDump.read(), None)
