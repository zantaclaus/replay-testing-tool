package replay.adapter

import java.util.{List as JavaList, Set as JavaSet}

import munit.FunSuite

class ReplayAdapterSpec extends FunSuite:

  /** The smallest adapter: the four required members and nothing else. */
  private final class GreetingReplay extends ReplayAdapter[String]:
    def handler: String = "greet"
    def states: JavaSet[String] = JavaSet.of("GREETED")
    def input(recordedInput: String): String = recordedInput
    def replay(name: String, calls: RecordedCalls): String = calls.answer("phrases", "lookup", name)

  private val adapter = GreetingReplay()

  test("an adapter owns the task type named like its handler unless it says otherwise"):
    assertEquals(adapter.taskTypes, JavaSet.of("greet"))

  test("the code under test is the adapter's package unless it says otherwise"):
    assertEquals(adapter.coverage.includes, JavaList.of("replay.adapter.*"))

  test("a new adapter has no rules"):
    assertEquals(adapter.rules, JavaList.of[Rule]())

  test("an adapter is unit-tested by passing the recorded calls as a lambda"):
    val output = adapter.replay("Ada", (service, operation, request) => s"$service.$operation answered $request")

    assertEquals(output, "phrases.lookup answered Ada")
