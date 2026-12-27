package replay.kit

import munit.FunSuite
import replay.kit.Fixtures.{codec, recorded, thrownBy}
import replay.kit.RecordedCallList.Asked

import scala.concurrent.ExecutionContext

class RecordedSpec extends FunSuite {

  private def nowhere: ExecutionContext = new ExecutionContext {
    def execute(task: Runnable): Unit = ()
    def reportFailure(cause: Throwable): Unit = ()
  }

  test("the client of a declared fake answers from the calls of this run") {
    val run = new Recorded(RecordedCallList.of(recorded("ask", "\"here\"")), nowhere)

    val told = run(Fake.of[PlainClient]("svc", codec)).ask(Ask("where"))

    assertEquals(told, Told("here"))
  }

  test("a call made by hand asks the recording with the given request and decodes its response") {
    val calls = RecordedCallList.of(recorded("count", "3"))
    val run = new Recorded(calls, nowhere)

    val count = run.call("svc", "count", "[\"a\",\"b\"]")(_.toInt)

    assertEquals((count, calls.asked), (3, List(Asked("svc", "count", "[\"a\",\"b\"]"))))
  }

  test("a call made by hand whose response does not decode is AnswerNotDecoded") {
    val run = new Recorded(RecordedCallList.of(recorded("count", "many")), nowhere)

    val thrown = thrownBy(run.call("svc", "count", "{}")(_.toInt))

    assertEquals(thrown.getClass.getName, classOf[AnswerNotDecoded].getName)
  }

  test("the execution context of a run is the one the run was made with") {
    val context = nowhere

    val run = new Recorded(RecordedCallList.of(), context)

    assert(run.executionContext eq context)
  }
}
