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

  for name <- List("address-line-1", "utf-8", "iso-8601", "oauth-2", "sha-256", "charge-3ds", "deadbeef", "face2face")
  do
    test(s"the field name '$name' is taken for an id and becomes *, which is the price of refusing ids by their shape"):
      assertEquals(Path.state(List(name)).text, "state:/*")

  for id <- List("CANARY-a7f3", "SKU_12345", "cus_NffrFeUfNV2Hib", "john_doe_1985", "user42", "WH-A12", "Lovelace") do
    test(s"known limit: the recorded value '$id' used as a map key passes for a name and is kept"):
      assertEquals(Path.state(List("members", id, "tier")).text, s"state:/members/$id/tier")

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

  test("a call whose real name has a part that starts with a digit is refused like an id"):
    assertEquals(CallName.parse("payments", "charge-3ds"), None)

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
      assertEquals(Path.read(text).map(_.text), Some(text))

  for (stored, read) <- List(
      "state:/members/CANARY-7f3a/tier" -> "state:/members/*/tier",
      "state:/batches/c60e32ac-9f9d-c33d-4d91-7195af3a2f7e" -> "state:/batches/*",
      "call:quota.reserve:request/items/ABC-123/sku" -> "call:quota.reserve:request/items/*/sku",
      "state:/lines/0/total" -> "state:/lines/*/total",
      "state:/lines//total" -> "state:/lines/*/total",
      "state:/lines/**" -> "state:/lines/*"
    )
  do
    test(s"the path $stored, stored when an id still passed for a name, reads as $read"):
      assertEquals(Path.read(stored).map(_.text), Some(read))

  test("a call stored under a name that looks like an id keeps it, and is told from a path made today"):
    val stored = Path.read("call:inventory.CANARY-7f3a").get

    assertEquals(stored.text, "call:inventory.CANARY-7f3a")
    assert(!stored.isMadeToday)

  for text <- List("state:/lines/*/total", "call:quota.reserve", "call:quota.reserve:request/items/*/sku") do
    test(s"the path $text is one the engine makes today"):
      assert(Path.read(text).get.isMadeToday)

  for text <- List(
      "",
      "state:",
      "state:allocation",
      "output:/total",
      "call:quota",
      "call:quota.reserve:request",
      "call:quota.reserve:response/code",
      "call:*.reserve",
      "call:quota.re serve",
      "call:42.reserve"
    )
  do
    test(s"'$text' never was a path"):
      assertEquals(Path.read(text), None)

  test("paths sort by their text"):
    val paths = List(Path.state(List("total")), Path.call(quotaReserve), Path.state(List("lines", "0")))

    assertEquals(paths.sorted.map(_.text), List("call:quota.reserve", "state:/lines/*", "state:/total"))
