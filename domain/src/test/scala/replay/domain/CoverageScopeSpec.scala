package replay.domain

import munit.FunSuite

class CoverageScopeSpec extends FunSuite:

  test("a scope of class-name patterns can be given to the agent"):
    assert(
      CoverageScope(
        List("com.example.allocation.*", "com.example.Money$?"),
        List("com.example.allocation.generated.*")
      ).isUsable
    )

  test("a scope that includes nothing cannot"):
    assert(!CoverageScope(Nil, List("com.example.*")).isUsable)

  for entry <- List("com.example.*:org.other.*", "com.example.*,output=file", "com/example/*", "com.example.* ", "") do
    test(s"a scope with the entry '$entry' cannot, because the agent would read it as something else"):
      assert(!CoverageScope(List(entry), Nil).isUsable)
      assert(!CoverageScope(List("com.example.*"), List(entry)).isUsable)

  test("what is measured for a handler leaves out test classes and the adapter with everything nested in it"):
    val scope = CoverageScope(List("com.example.allocation.*"), List("com.example.allocation.generated.*"))

    val measured = scope.measuredFor("com.example.allocation.AllocateOrderReplay")

    assertEquals(measured.includes, scope.includes)
    assertEquals(
      measured.excludes,
      List(
        "com.example.allocation.generated.*",
        "*Spec",
        "*Spec$*",
        "*Test",
        "*Test$*",
        "com.example.allocation.AllocateOrderReplay",
        "com.example.allocation.AllocateOrderReplay$*"
      )
    )

  test("an adapter class that would end the agent's option makes what is measured unusable"):
    val scope = CoverageScope(List("com.example.*"), Nil)

    assert(!scope.measuredFor("com.example.Replay,output=file").isUsable)
