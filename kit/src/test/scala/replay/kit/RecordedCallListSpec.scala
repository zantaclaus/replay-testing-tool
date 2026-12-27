package replay.kit

import munit.FunSuite
import replay.kit.Fixtures.thrownBy
import replay.kit.RecordedCallList.{Asked, Call, Unrecorded}

class RecordedCallListSpec extends FunSuite {

  test("a listed call answers once, in listed order for the same service and operation") {
    val calls = RecordedCallList.of(
      Call("inventory", "lookup", "first"),
      Call("quota", "reserve", "other"),
      Call("inventory", "lookup", "second")
    )

    val answers = List.fill(2)(calls.answer("inventory", "lookup", "{}"))

    assertEquals(answers, List("first", "second"))
  }

  test("a call listed twice as one value answers twice") {
    val inStock = Call("inventory", "lookup", "stock")
    val calls = RecordedCallList.of(inStock, inStock, Call("quota", "reserve", "granted"))

    val answers = List.fill(2)(calls.answer("inventory", "lookup", "{}"))

    assertEquals((answers, calls.neverAsked), (List("stock", "stock"), List(Call("quota", "reserve", "granted"))))
  }

  test("a call with none left throws Unrecorded naming the service and the operation") {
    val calls = RecordedCallList.of(Call("inventory", "lookup", "only"))
    calls.answer("inventory", "lookup", "{}")

    val thrown = intercept[Unrecorded](calls.answer("inventory", "lookup", "{}"))

    assertEquals((thrown.service, thrown.operation), ("inventory", "lookup"))
  }

  test("what was asked is kept in order with its request, answered or not") {
    val calls = RecordedCallList.of(Call("inventory", "lookup", "stock"))

    calls.answer("inventory", "lookup", "\"sku-a\"")
    intercept[Unrecorded](calls.answer("quota", "reserve", "\"member\""))

    assertEquals(
      calls.asked,
      List(Asked("inventory", "lookup", "\"sku-a\""), Asked("quota", "reserve", "\"member\""))
    )
  }

  for ((service, operation) <- List("order-2026" -> "reserve", "quota" -> "charge-3ds"))
    test(s"a call to $service.$operation is refused as NotACallName, as the tool refuses it in a replay") {
      val calls = RecordedCallList.of(Call(service, operation, "answer"))

      val thrown = thrownBy(calls.answer(service, operation, "{}"))

      assertEquals(thrown.getClass.getName, classOf[NotACallName].getName)
    }

  test("listed calls nothing asked for are named") {
    val unused = Call("quota", "reserve", "granted")
    val calls = RecordedCallList.of(Call("inventory", "lookup", "stock"), unused)

    calls.answer("inventory", "lookup", "{}")

    assertEquals(calls.neverAsked, List(unused))
  }
}
