package replay.adapter

import munit.FunSuite

class NameSpec extends FunSuite:

  for text <- Names.valid do
    test(s"'${text.take(12)}' (${text.length} characters) is a name"):
      assert(Name.isName(text))

  for text <- Names.invalid do
    test(s"'${text.take(12)}' (${text.length} characters) is not a name"):
      assert(!Name.isName(text))
