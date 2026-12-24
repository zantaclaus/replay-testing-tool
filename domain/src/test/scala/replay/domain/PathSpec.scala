package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.call

class PathSpec extends FunSuite:

  private val quotaReserve = call("quota", "reserve")

  test("a path in the output is written state:/<segments>"):
    assertEquals(Path.state(List("allocation", "total")).text, "state:/allocation/total")

  test("a path in a request is written call:<service>.<operation>:request/<segments>"):
    assertEquals(Path.request(quotaReserve, List("traceId")).text, "call:quota.reserve:request/traceId")

  test("a whole call is written call:<service>.<operation>"):
    assertEquals(Path.call(quotaReserve).text, "call:quota.reserve")

  test("the whole output is written state:/"):
    assertEquals(Path.state(Nil).text, "state:/")

  test("a list index becomes *"):
    assertEquals(Path.state(List("lines", "0", "total")).text, "state:/lines/*/total")

  test("the same field of two list items is the same path"):
    assertEquals(Path.state(List("lines", "3", "total")), Path.state(List("lines", "17", "total")))

  for key <- List(
      "ada@example.com",
      "8f14e45f-ceea-467f-a9d1",
      "c60e32ac-9f9d-c33d-4d91-7195af3a2f7e",
      "c60e32ac9f9dc33d4d917195af3a2f7e",
      "deadbeef-cafe-face-abcd-defacedfaded",
      "CANARY-7f3a",
      "ABC-123",
      "order-2026-12-01",
      "Ada Lovelace",
      "4111111111111111",
      "",
      "a/b",
      "*",
      "ก",
      "x" * 65
    )
  do
    test(s"a map key that is not a name, such as '$key', becomes *"):
      assertEquals(Path.state(List("members", key, "tier")).text, "state:/members/*/tier")

  for name <- List("total", "warehouseId", "warehouse_id", "warehouse-id", "_meta", "x1", "ec2", "feedback", "x" * 64)
  do
    test(s"the field name '$name' is kept"):
      assertEquals(Path.state(List(name)).text, s"state:/$name")

  test("request segments are generalised like output segments"):
    assertEquals(Path.request(quotaReserve, List("items", "2", "sku")).text, "call:quota.reserve:request/items/*/sku")

  for (service, operation) <- List(
      ("quota", "ada@example.com"),
      ("inventory", "CANARY-7f3a"),
      ("c60e32ac-9f9d-c33d-4d91-7195af3a2f7e", "reserve"),
      ("42", "reserve"),
      ("quota.eu", "reserve"),
      ("", "reserve"),
      ("quota", "re serve")
    )
  do
    test(s"'$service' and '$operation' do not name a call"):
      assertEquals(CallName.parse(service, operation), None)

  for text <- List(
      "state:/",
      "state:/allocation/total",
      "state:/lines/*/total",
      "call:quota.reserve",
      "call:quota.reserve:request/",
      "call:quota.reserve:request/items/*/sku"
    )
  do
    test(s"the path $text reads back from its text"):
      assertEquals(Path.parse(text).map(_.text), Some(text))

  for text <- List(
      "",
      "state:",
      "state:allocation",
      "state:/lines/0/total",
      "state:/lines//total",
      "state:/ada@example.com",
      "state:/members/CANARY-7f3a/tier",
      "call:quota.reserve:request/c60e32ac-9f9d-c33d-4d91-7195af3a2f7e",
      "state:/lines/**",
      "call:quota",
      "call:quota.reserve:response/code",
      "call:*.reserve",
      "call:quota.reserve:request",
      "output:/total"
    )
  do
    test(s"'$text' is not a generalised path"):
      assertEquals(Path.parse(text), None)

  test("paths sort by their text"):
    val paths = List(Path.state(List("total")), Path.call(quotaReserve), Path.state(List("lines", "0")))

    assertEquals(paths.sorted.map(_.text), List("call:quota.reserve", "state:/lines/*", "state:/total"))
