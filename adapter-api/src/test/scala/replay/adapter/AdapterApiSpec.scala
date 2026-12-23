package replay.adapter

import java.util.Properties

import munit.FunSuite
import scala.util.Using

class AdapterApiSpec extends FunSuite:

  test("the version resource states the same version as the constant"):
    val properties = Properties()
    Using.resource(getClass.getClassLoader.getResourceAsStream(AdapterApi.VERSION_RESOURCE))(properties.load)

    assertEquals(properties.getProperty("version"), AdapterApi.VERSION.toString)
