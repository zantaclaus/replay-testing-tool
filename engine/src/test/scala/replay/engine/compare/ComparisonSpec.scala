package replay.engine.compare

import munit.FunSuite
import replay.engine.fixture.Values.{call, json, shown}

class ComparisonSpec extends FunSuite:

  private def stateDifferences(recorded: String, replayed: String): List[String] =
    shown(Comparison.state(json(recorded), json(replayed)))

  test("equal documents have no difference"):
    assertEquals(
      stateDifferences("""{"total":10,"lines":[{"sku":"a"}]}""", """{"total":10,"lines":[{"sku":"a"}]}"""),
      Nil
    )

  test("the order of an object's fields is no difference"):
    assertEquals(stateDifferences("""{"a":1,"b":2}""", """{"b":2,"a":1}"""), Nil)

  test("the same number written another way is no difference"):
    assertEquals(stateDifferences("""{"total":10}""", """{"total":10.0}"""), Nil)

  test("a field that was recorded and is not produced is missing"):
    assertEquals(
      stateDifferences("""{"total":10,"warehouse":"BKK"}""", """{"total":10}"""),
      List("state:/warehouse missing")
    )

  test("a field that is produced and was not recorded is added"):
    assertEquals(
      stateDifferences("""{"total":10}""", """{"total":10,"warehouseId":"BKK"}"""),
      List("state:/warehouseId added")
    )

  test("a field recorded as null and left out by the new code is missing, one written as null for none is added"):
    assertEquals(stateDifferences("""{"warehouse":null}""", "{}"), List("state:/warehouse missing"))
    assertEquals(stateDifferences("{}", """{"warehouse":null}"""), List("state:/warehouse added"))

  for (name, recorded, replayed) <- List(
      ("number", "10", "11"),
      ("string", "\"ALLOCATED\"", "\"REJECTED\""),
      ("boolean", "true", "false")
    )
  do
    test(s"another $name of the same JSON type is changed"):
      assertEquals(
        stateDifferences(s"""{"field":$recorded}""", s"""{"field":$replayed}"""),
        List("state:/field changed")
      )

  for (was, is, recorded, replayed) <- List(
      ("a number", "a string", "10", "\"10\""),
      ("null", "a number", "null", "10"),
      ("an object", "a list", "{}", "[]"),
      ("a string", "an object", "\"x\"", "{\"x\":1}")
    )
  do
    test(s"$is where $was was recorded is a difference of type"):
      assertEquals(stateDifferences(s"""{"field":$recorded}""", s"""{"field":$replayed}"""), List("state:/field type"))

  test("a difference deep in the document is named by every field on the way"):
    assertEquals(
      stateDifferences("""{"allocation":{"summary":{"total":1}}}""", """{"allocation":{"summary":{"total":2}}}"""),
      List("state:/allocation/summary/total changed")
    )

  test("list items are compared by index, and the index is not part of the path"):
    assertEquals(
      stateDifferences("""{"lines":[{"total":1},{"total":2}]}""", """{"lines":[{"total":1},{"total":3}]}"""),
      List("state:/lines/*/total changed")
    )

  test("every place that differs is found, also when the places generalise to one path"):
    val found =
      Comparison.state(json("""{"lines":[{"total":1},{"total":2}]}"""), json("""{"lines":[{"total":8},{"total":9}]}"""))

    assertEquals(shown(found), List("state:/lines/*/total changed", "state:/lines/*/total changed"))

  test("an item that was recorded and is not produced is missing, one that is new is added"):
    assertEquals(stateDifferences("""{"lines":[1,2,3]}""", """{"lines":[1,2]}"""), List("state:/lines/* missing"))
    assertEquals(stateDifferences("""{"lines":[1]}""", """{"lines":[1,2]}"""), List("state:/lines/* added"))

  test("documents of another JSON type differ at the root"):
    assertEquals(stateDifferences("""{"total":1}""", """[1]"""), List("state:/ type"))

  test("several differences in one document are all found"):
    assertEquals(
      stateDifferences("""{"a":1,"b":"x","c":true}""", """{"a":2,"b":3,"d":true}"""),
      List("state:/a changed", "state:/b type", "state:/c missing", "state:/d added")
    )

  test("a difference in a request is named by its call"):
    val found = Comparison.request(call("quota", "reserve"), json("""{"amount":5}"""), json("""{"amount":6}"""))

    assertEquals(shown(found), List("call:quota.reserve:request/amount changed"))

  test("data used as a field name is not part of the path"):
    assertEquals(
      stateDifferences("""{"byMember":{"ada@example.com":1}}""", """{"byMember":{"ada@example.com":2}}"""),
      List("state:/byMember/* changed")
    )
