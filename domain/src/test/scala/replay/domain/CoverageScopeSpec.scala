package replay.domain

import munit.FunSuite
import replay.adapter.{CoverageEntries, CoverageScope as AdapterScope}

import java.util.List as JavaList
import scala.util.Try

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

  for entry <- CoverageEntries.valid do
    test(s"a scope with the entry '$entry' can"):
      assert(CoverageScope(List(entry), List(entry)).isUsable)

  for entry <- CoverageEntries.invalid do
    test(s"a scope with the entry '$entry' cannot, because the agent would read it as something else"):
      assert(!CoverageScope(List(entry), Nil).isUsable)
      assert(!CoverageScope(List("com.example.*"), List(entry)).isUsable)

  test("the scopes an adapter may build are exactly the scopes that can be given to the agent"):
    for entry <- CoverageEntries.valid ++ CoverageEntries.invalid do
      val adapterAccepts = Try(AdapterScope(JavaList.of(entry), JavaList.of(entry))).isSuccess

      assertEquals(CoverageScope(List(entry), List(entry)).isUsable, adapterAccepts, entry)

  test(
    "what is measured for a handler leaves out test classes, macro classes and the adapter with everything nested in it"
  ):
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
        "*$anon$lazy$macro$*",
        "com.example.allocation.AllocateOrderReplay",
        "com.example.allocation.AllocateOrderReplay$*"
      )
    )

  test("an adapter class that would end the agent's option makes what is measured unusable"):
    val scope = CoverageScope(List("com.example.*"), Nil)

    assert(!scope.measuredFor("com.example.Replay,output=file").isUsable)
