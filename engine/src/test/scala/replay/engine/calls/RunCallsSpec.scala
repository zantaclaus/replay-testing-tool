package replay.engine.calls

import munit.FunSuite
import replay.domain.RuleKind
import replay.engine.compare.Rules
import replay.engine.fixture.Values.{approved, call, json, shown}

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import scala.util.Try

class RunCallsSpec extends FunSuite:

  private def recorded(service: String, operation: String, request: String, response: String): RecordedCall =
    RecordedCall(call(service, operation), json(request), json(response))

  private def lookup(sku: String, stock: Int): RecordedCall =
    recorded("inventory", "lookup", s"""{"sku":"$sku"}""", s"""{"stock":$stock}""")

  private def calls(recorded: RecordedCall*)(using rules: Rules = new Rules(Nil)): RunCalls =
    new RunCalls(recorded.toVector, rules)

  private val ignoreTraceId = new Rules(List(approved(RuleKind.Ignore, "call:*.*:request/traceId")))

  test("a call is answered with the response production got"):
    val run = calls(lookup("a", stock = 3))

    assertEquals(run.answer("inventory", "lookup", """{"sku":"a"}"""), """{"stock":3}""")
    assertEquals(run.close(), CallsOutcome(failure = None, differences = Nil))

  test("a service called several times is answered by what was asked, not by the order of asking"):
    val run = calls(lookup("a", stock = 1), lookup("b", stock = 2), lookup("c", stock = 3))

    val answers = List("c", "a", "b").map(sku => run.answer("inventory", "lookup", s"""{"sku":"$sku"}"""))

    assertEquals(answers, List("""{"stock":3}""", """{"stock":1}""", """{"stock":2}"""))
    assertEquals(run.close().differences, Nil)

  test("once a request differs, it may take the answer of a recorded call that a later request equals"):
    val run = calls(lookup("a", stock = 1), lookup("b", stock = 2))

    val answers = List("c", "a").map(sku => run.answer("inventory", "lookup", s"""{"sku":"$sku"}"""))

    assertEquals(answers, List("""{"stock":1}""", """{"stock":2}"""))
    assertEquals(shown(run.close().differences), List.fill(2)("call:inventory.lookup:request/sku changed"))

  test("equal requests are answered in the order production got its answers"):
    val run = calls(lookup("a", stock = 1), lookup("a", stock = 2))

    val answers = List.fill(2)(run.answer("inventory", "lookup", """{"sku":"a"}"""))

    assertEquals(answers, List("""{"stock":1}""", """{"stock":2}"""))

  test("calls to other services and operations are not candidates"):
    val run = calls(
      recorded("quota", "reserve", """{"sku":"a"}""", """{"from":"quota.reserve"}"""),
      recorded("inventory", "release", """{"sku":"a"}""", """{"from":"inventory.release"}"""),
      recorded("inventory", "lookup", """{"sku":"z"}""", """{"from":"inventory.lookup"}""")
    )

    assertEquals(run.answer("inventory", "lookup", """{"sku":"a"}"""), """{"from":"inventory.lookup"}""")

  test("a request is equal when all that differs is ignored by an approved rule"):
    val run = calls(
      recorded("inventory", "lookup", """{"sku":"a","traceId":"t-1"}""", """{"stock":1}"""),
      recorded("inventory", "lookup", """{"sku":"b","traceId":"t-2"}""", """{"stock":2}""")
    )(using ignoreTraceId)

    assertEquals(run.answer("inventory", "lookup", """{"sku":"b","traceId":"new"}"""), """{"stock":2}""")

  test("what an ignore rule dropped while matching is still reported, so that the rule is counted"):
    val run = calls(recorded("inventory", "lookup", """{"sku":"a","traceId":"t-1"}""", "{}"))(using ignoreTraceId)

    val _ = run.answer("inventory", "lookup", """{"sku":"a","traceId":"new"}""")

    assertEquals(shown(run.close().differences), List("call:inventory.lookup:request/traceId changed"))

  test("when no request is equal, the recorded call with the fewest differences answers and they are reported"):
    val run = calls(
      recorded("quota", "reserve", """{"member":"m-1","amount":5,"unit":"box"}""", """{"answer":"two differences"}"""),
      recorded("quota", "reserve", """{"member":"m-1","amount":7,"unit":"each"}""", """{"answer":"one difference"}""")
    )

    val answer = run.answer("quota", "reserve", """{"member":"m-1","amount":9,"unit":"each"}""")

    assertEquals(answer, """{"answer":"one difference"}""")
    assertEquals(
      shown(run.close().differences),
      List("call:quota.reserve missing", "call:quota.reserve:request/amount changed")
    )

  test("when several recorded calls are equally near, the one recorded first answers"):
    val run = calls(
      recorded("quota", "reserve", """{"amount":1}""", """{"answer":"first"}"""),
      recorded("quota", "reserve", """{"amount":2}""", """{"answer":"second"}""")
    )

    assertEquals(run.answer("quota", "reserve", """{"amount":3}"""), """{"answer":"first"}""")

  test("a recorded call answers once"):
    val run = calls(lookup("a", stock = 1))
    val _ = run.answer("inventory", "lookup", """{"sku":"a"}""")

    intercept[RuntimeException](run.answer("inventory", "lookup", """{"sku":"a"}"""))

    assertEquals(run.close().failure, Some(CallFailure.Unrecorded(call("inventory", "lookup"))))

  test("a call the recording lacks throws and marks the run as an unrecorded call"):
    val run = calls(lookup("a", stock = 1))

    intercept[RuntimeException](run.answer("fraud", "screen", """{"order":1}"""))

    assertEquals(run.close().failure, Some(CallFailure.Unrecorded(call("fraud", "screen"))))

  test("after an unrecorded call every later call throws too, so a handler that catches cannot go on"):
    val run = calls(lookup("a", stock = 1))
    val swallowed = Try(run.answer("fraud", "screen", """{"order":1}"""))

    val later = Try(run.answer("inventory", "lookup", """{"sku":"a"}"""))

    assert(swallowed.isFailure)
    assert(later.isFailure)
    assertEquals(run.close().failure, Some(CallFailure.Unrecorded(call("fraud", "screen"))))

  test("a recorded call the new code never makes is a missing difference at the call"):
    val run = calls(lookup("a", stock = 1), recorded("quota", "reserve", "{}", "{}"))
    val _ = run.answer("inventory", "lookup", """{"sku":"a"}""")

    assertEquals(shown(run.close().differences), List("call:quota.reserve missing"))

  for (what, service, operation, malformed) <- List(
      ("a service", "ada@example.com", "lookup", "ada@example.com"),
      ("an operation", "inventory", "lookup order 17", "lookup order 17"),
      ("a null service", null, "lookup", "null"),
      ("a null operation", "inventory", null, "null")
    )
  do
    test(s"$what that is not shaped like a name throws and marks the run, and is kept nowhere"):
      val run = calls(lookup("a", stock = 1))

      val thrown = intercept[RuntimeException](run.answer(service, operation, "{}"))
      val outcome = run.close()

      assertEquals(outcome.failure, Some(CallFailure.MalformedName))
      assert(!s"$outcome ${thrown.getMessage}".contains(malformed))

  test("a request that is not JSON differs from the recorded one by type"):
    val run = calls(lookup("a", stock = 1))

    val _ = run.answer("inventory", "lookup", "sku a")

    assertEquals(shown(run.close().differences), List("call:inventory.lookup:request/ type"))

  test("a call after the run has ended is refused and changes nothing"):
    val run = calls(lookup("a", stock = 1))
    val ended = run.close()

    intercept[IllegalStateException](run.answer("inventory", "lookup", """{"sku":"a"}"""))
    intercept[IllegalStateException](run.answer("fraud", "screen", "{}"))

    assertEquals(run.close(), ended)
    assertEquals(shown(ended.differences), List("call:inventory.lookup missing"))

  test("calls from many threads at once are each answered by a recorded call of their own"):
    val askers = 8
    val perAsker = 250
    val run = calls(List.tabulate(askers * perAsker)(number => lookup(s"sku-$number", stock = number))*)
    val pool = Executors.newFixedThreadPool(askers)
    val together = new CountDownLatch(1)

    val answers =
      try
        val asked = List.tabulate(askers): asker =>
          pool.submit: () =>
            together.await()
            List.tabulate(perAsker): index =>
              run.answer("inventory", "lookup", s"""{"sku":"sku-${asker * perAsker + index}"}""")
        together.countDown()
        asked.flatMap(_.get(30, TimeUnit.SECONDS))
      finally pool.shutdownNow(): Unit

    assertEquals(answers, List.tabulate(askers * perAsker)(number => s"""{"stock":$number}"""))
    assertEquals(run.close(), CallsOutcome(failure = None, differences = Nil))
