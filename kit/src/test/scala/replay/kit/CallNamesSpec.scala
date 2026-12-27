package replay.kit

import munit.FunSuite

/** The cases are those of `replay.domain.Name`, whose rule the kit repeats. */
class CallNamesSpec extends FunSuite {

  private val names = List("quota", "reserve", "_internal", "stock-release", "lookupV2", "n" * 64)
  private val notNames = List("", "9lives", "n" * 65, "has space", "a.b", "$plus", "order-2026", "deadbeef")
  private val idParts = List("address-line-1", "ABC-123", "trace-0a1b2c3d4e")

  for (name <- names)
    test(s"${name.take(12)} (${name.length} characters) is a call name") {
      assert(CallNames.isName(name))
    }

  for (text <- notNames ++ idParts)
    test(s"'${text.take(12)}' (${text.length} characters) is not a call name") {
      assert(!CallNames.isName(text))
    }
}
