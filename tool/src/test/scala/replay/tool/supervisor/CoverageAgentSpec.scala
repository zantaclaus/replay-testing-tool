package replay.tool.supervisor

import munit.FunSuite
import replay.domain.CoverageScope

import java.nio.file.Path

class CoverageAgentSpec extends FunSuite:

  private val described = CoverageScope(includes = List("com.example.allocation.*"), excludes = List("*.Generated"))
  private val scope = CoverageAgent.scope(described, adapterClass = "com.example.allocation.AllocateOrderReplay")

  test("the scope measures what the adapter describes"):
    assertEquals(scope.includes, described.includes)

  test("the scope leaves out what the adapter leaves out, test classes, and the adapter with what is nested in it"):
    assertEquals(
      scope.excludes,
      List(
        "*.Generated",
        "*Spec",
        "*Spec$*",
        "*Test",
        "*Test$*",
        "com.example.allocation.AllocateOrderReplay",
        "com.example.allocation.AllocateOrderReplay$*"
      )
    )

  test("the scope of an ordinary adapter class is usable"):
    assert(scope.isUsable)

  test("an adapter class that would end the agent's option makes the scope unusable"):
    assert(!CoverageAgent.scope(described, adapterClass = "com.example.Replay,output=file").isUsable)

  test("the agent is given the scope and told to write no file"):
    assertEquals(
      CoverageAgent
        .option(Path.of("/opt/replay/jacocoagent.jar"), CoverageScope(List("a.*", "b.C"), List("*Spec", "a.D"))),
      "-javaagent:/opt/replay/jacocoagent.jar=includes=a.*:b.C,excludes=*Spec:a.D,output=none"
    )
