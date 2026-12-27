package replay.tool.coverage

import munit.FunSuite
import replay.tool.TestSettings
import replay.tool.supervisor.JvmCommand

import java.nio.file.Path

class DescribeJvmSpec extends FunSuite:

  private val command =
    DescribeJvm.command(TestSettings.replay, Path.of("/images/1"), "allocate-order", Path.of("/tmp/description.json"))

  test("the JVM that describes an adapter has a small heap of its own, not a share of the machine"):
    assertEquals(command.filter(_.startsWith("-Xmx")), List("-Xmx256m"))

  test("the JVM that describes an adapter runs image code, so it has the flags that keep recorded values off the disk"):
    assertEquals(JvmCommand.safetyFlags.filterNot(command.contains), Nil)
