package replay.adapter

import java.util.List as JavaList

import munit.FunSuite

class CoverageScopeSpec extends FunSuite:

  test("the scope of a class is its package and sub-packages"):
    assertEquals(CoverageScope.packageOf(classOf[CoverageScopeSpec]).includes, JavaList.of("replay.adapter.*"))

  test("several packages are all included and nothing is excluded"):
    val scope = CoverageScope.packages("com.example.allocation", "com.example.pricing")

    assertEquals(scope.includes, JavaList.of("com.example.allocation.*", "com.example.pricing.*"))
    assertEquals(scope.excludes, JavaList.of[String]())

  test("classes are added to the packages already included"):
    val scope = CoverageScope.packages("com.example.allocation").withClasses("com.example.shared.Money")

    assertEquals(scope.includes, JavaList.of("com.example.allocation.*", "com.example.shared.Money"))

  test("excluded patterns add up"):
    val scope = CoverageScope
      .packages("com.example.allocation")
      .excluding("com.example.allocation.generated.*")
      .excluding("com.example.allocation.Legacy$*")

    assertEquals(scope.excludes, JavaList.of("com.example.allocation.generated.*", "com.example.allocation.Legacy$*"))

  test("a scope that includes nothing is refused"):
    val refused = intercept[IllegalArgumentException](CoverageScope.packages())

    assertEquals(refused.getMessage, "a coverage scope includes at least one pattern")

  for entry <- CoverageEntries.valid do
    test(s"the pattern '$entry' may be included and excluded"):
      val scope = CoverageScope.packages("com.example").withClasses(entry).excluding(entry)

      assertEquals(scope.includes, JavaList.of("com.example.*", entry))
      assertEquals(scope.excludes, JavaList.of(entry))

  for entry <- CoverageEntries.invalid do
    test(s"the pattern '$entry' is refused, because the agent would read it as something else"):
      val included = intercept[IllegalArgumentException](CoverageScope.packages("com.example").withClasses(entry))
      val excluded = intercept[IllegalArgumentException](CoverageScope.packages("com.example").excluding(entry))

      assertEquals(included.getMessage, s"not a class-name pattern: $entry")
      assertEquals(excluded.getMessage, s"not a class-name pattern: $entry")

  test("a scope does not change when the list it was made from changes"):
    val includes = java.util.ArrayList(JavaList.of("com.example.*"))
    val scope = CoverageScope(includes, JavaList.of())

    includes.add("org.other.*")

    assertEquals(scope.includes, JavaList.of("com.example.*"))
