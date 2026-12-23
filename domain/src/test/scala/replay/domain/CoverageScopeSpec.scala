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
