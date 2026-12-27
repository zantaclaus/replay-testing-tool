package replay.domain

import munit.FunSuite
import replay.adapter.{Name as AdapterName, Names}

class NameSpec extends FunSuite:

  for text <- Names.valid ++ Names.invalid do
    test(s"'${text.take(12)}' (${text.length} characters) is a name exactly when the contract says it is one"):
      assertEquals(Name.isName(text), AdapterName.isName(text))
