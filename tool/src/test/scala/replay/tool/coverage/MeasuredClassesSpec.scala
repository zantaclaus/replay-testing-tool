package replay.tool.coverage

import munit.FunSuite
import replay.domain.CoverageScope
import replay.tool.vocabulary.ReportWarning

class MeasuredClassesSpec extends FunSuite:

  private val adapter = "com.example.allocation.AllocationAdapter"
  private val scope = CoverageScope(
    includes = List("com.example.allocation.*", "com.example.shared.Money"),
    excludes = List("com.example.allocation.generated.*")
  )

  private def measured(scope: CoverageScope = scope) =
    MeasuredClasses.of(scope, adapter).fold(warning => fail(s"no measured classes: ${warning.word}"), identity)

  test("the agent is given the scope, without test classes, macro classes and the adapter, and writes nowhere"):
    assertEquals(
      measured().agentOption,
      "includes=com.example.allocation.*:com.example.shared.Money," +
        "excludes=com.example.allocation.generated.*:*Spec:*Spec$*:*Test:*Test$*:*$anon$lazy$macro$*:" +
        "com.example.allocation.AllocationAdapter:com.example.allocation.AllocationAdapter$*," +
        "output=none"
    )

  test("a class the scope includes is measured, with what is nested in it"):
    assert(measured().holds("com/example/allocation/Allocator"))
    assert(measured().holds("com/example/allocation/lines/Allocator$Line"))
    assert(measured().holds("com/example/shared/Money"))

  test("a class the scope does not include, or excludes, is not measured"):
    assert(!measured().holds("com/example/shipping/Parcel"))
    assert(!measured().holds("com/example/shared/Currency"))
    assert(!measured().holds("com/example/allocation/generated/Codecs"))

  for testClass <- List("AllocatorSpec", "AllocatorSpec$Orders", "AllocatorTest", "AllocatorTest$1") do
    test(s"the test class $testClass is not measured, whatever the scope says"):
      assert(!measured(CoverageScope(List("*"), Nil)).holds(s"com/example/allocation/$testClass"))

  for macroClass <- List("LineState$anon$lazy$macro$35$1", "LineState$anon$lazy$macro$35$1$$anon$1") do
    test(s"the class $macroClass, which a macro wrote, is not measured"):
      assert(!measured().holds(s"com/example/allocation/$macroClass"))

  test("the class of an object, which holds the lambdas its author wrote, is measured beside the classes of macros"):
    assert(measured().holds("com/example/allocation/LineState$"))
    assert(measured().holds("com/example/allocation/LineState$$anon$1"))

  test("the adapter is not measured, nor what is nested in it"):
    assert(!measured().holds("com/example/allocation/AllocationAdapter"))
    assert(!measured().holds("com/example/allocation/AllocationAdapter$Input"))

  for entry <- List("com.example.*,output=file", "com.example.*:org.other.*", "com/example/*") do
    test(s"a scope with the entry '$entry' gives no agent option, and the warning 'coverage scope unusable'"):
      assertEquals(
        MeasuredClasses.of(CoverageScope(List(entry), Nil), adapter).map(_.agentOption),
        Left(ReportWarning.CoverageScopeUnusable)
      )

  test("a scope that includes nothing gives no agent option, and the warning 'coverage scope unusable'"):
    assertEquals(
      MeasuredClasses.of(CoverageScope(Nil, Nil), adapter).map(_.agentOption),
      Left(ReportWarning.CoverageScopeUnusable)
    )
