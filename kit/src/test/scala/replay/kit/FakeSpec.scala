package replay.kit

import munit.FunSuite
import replay.adapter.RecordedCalls
import replay.kit.Fixtures.{codec, recorded, thrownBy, NotJson}
import replay.kit.RecordedCallList.{Asked, Unrecorded}

import java.lang.reflect.{Type, UndeclaredThrowableException}
import scala.collection.mutable.ListBuffer
import scala.concurrent.ExecutionContext

class FakeSpec extends FunSuite {

  private val plain = Fake.of[PlainClient]("svc", codec)
  private val async = Fake.of[AsyncClient]("svc", codec)

  private val canary = "CANARY-a7f3"

  /** A JSON library that finds its codecs by reflection says yes to every type. */
  private val reflective: JsonCodec = new JsonCodec {
    def supports(valueType: Type): Boolean = true
    def write(value: Any, valueType: Type): String = "{}"
    def read(json: String, valueType: Type): Any = Told(json)
  }

  /** The recording after its run ended or timed out, as the contract describes it. */
  private val ended: RecordedCalls = (_, _, _) => throw new IllegalStateException

  private def contextOfNoTask: ExecutionContext = new ExecutionContext {
    def execute(task: Runnable): Unit = throw new AssertionError("no task was expected")
    def reportFailure(cause: Throwable): Unit = ()
  }

  test("a method call is one recorded call named by the service and the method") {
    val calls = RecordedCallList.of(recorded("ask", "\"here\""))

    plain.answeredFrom(calls).ask(Ask("where"))

    assertEquals(calls.asked.map(asked => (asked.service, asked.operation)), List(("svc", "ask")))
  }

  test("a single argument is the request as the codec writes it") {
    val calls = RecordedCallList.of(recorded("ask", "\"here\""))

    plain.answeredFrom(calls).ask(Ask("where"))

    assertEquals(calls.asked.map(_.request), List("\"where\""))
  }

  test("several arguments are one request object keyed by their names, in order") {
    val calls = RecordedCallList.of(recorded("pair", "\"both\""))

    plain.answeredFrom(calls).pair(Ask("where"), 2)

    assertEquals(calls.asked.map(_.request), List("""{"first":"where","count":2}"""))
  }

  test("a method without arguments asks with an empty object") {
    val calls = RecordedCallList.of(recorded("latest", "\"news\""))

    plain.answeredFrom(calls).latest()

    assertEquals(calls.asked.map(_.request), List("{}"))
  }

  test("an ExecutionContext argument is left out of the request") {
    val calls = RecordedCallList.of(recorded("within", "\"here\""))

    plain.answeredFrom(calls).within(Ask("where"))(contextOfNoTask)

    assertEquals(calls.asked.map(_.request), List("\"where\""))
  }

  test("the recorded response is read as the method's return type") {
    val client = plain.answeredFrom(RecordedCallList.of(recorded("ask", "\"here\""), recorded("size", "4")))

    val answers = (client.ask(Ask("where")), client.size(Ask("how many")))

    assertEquals(answers, (Told("here"), 4))
  }

  test("a method that returns a Future gets the answer as a completed Future") {
    val client = async.answeredFrom(RecordedCallList.of(recorded("ask", "\"here\"")))

    val answer = client.ask(Ask("where"))

    assertEquals(answer.value.map(_.get), Some(Told("here")))
  }

  test("a method that returns Unit asks the recording and drops the response") {
    val calls = RecordedCallList.of(recorded("note", "\"dropped\""))

    plain.answeredFrom(calls).note(Told("this"))

    assertEquals(calls.asked, List(Asked("svc", "note", "\"this\"")))
  }

  test("a method that returns a Future of Unit asks the recording and completes with Unit") {
    val calls = RecordedCallList.of(recorded("tell", "\"dropped\""))

    val done = async.answeredFrom(calls).tell(Told("this"))

    assertEquals((done.value.map(_.get), calls.asked), (Some(()), List(Asked("svc", "tell", "\"this\""))))
  }

  test("a concrete method of the trait runs its own code over the faked ones") {
    val client = plain.answeredFrom(RecordedCallList.of(recorded("ask", "\"here\"")))

    val shouted = client.shout(Ask("where"))

    assertEquals(shouted, Told("HERE"))
  }

  test("a checked exception from a concrete method reaches the caller wrapped in UndeclaredThrowableException") {
    val client = plain.answeredFrom(RecordedCallList.of())

    val thrown = thrownBy(client.refuse(Ask("where")))

    assertEquals(
      (thrown.getClass.getName, thrown.getCause.getClass.getName),
      (classOf[UndeclaredThrowableException].getName, classOf[NotJson].getName)
    )
  }

  test("calls reach the recording in the order the methods were called, on the calling thread") {
    val seen = ListBuffer.empty[(String, Thread)]
    val calls: RecordedCalls = (_, operation, _) => {
      seen += operation -> Thread.currentThread
      "\"here\""
    }
    val client = async.answeredFrom(calls)

    client.tell(Told("first"))
    client.ask(Ask("second"))

    assertEquals(seen.toList, List("tell", "ask").map(_ -> Thread.currentThread))
  }

  test("an unrecorded call throws what the recording threw") {
    val client = plain.answeredFrom(RecordedCallList.of())

    val thrown = thrownBy(client.ask(Ask("where")))

    assertEquals(thrown.getClass.getName, classOf[Unrecorded].getName)
  }

  test("an unrecorded call fails the Future of a method that returns one with what the recording threw") {
    val client = async.answeredFrom(RecordedCallList.of())

    val answer = client.ask(Ask("where"))

    assertEquals(answer.value.map(_.failed.get.getClass.getName), Some(classOf[Unrecorded].getName))
  }

  test("a call made after the run ended throws what the recording throws, or fails the Future with it") {
    val thrown = thrownBy(plain.answeredFrom(ended).ask(Ask("where")))
    val failed = async.answeredFrom(ended).ask(Ask("where")).value

    assertEquals(
      (thrown.getClass.getName, failed.map(_.failed.get.getClass.getName)),
      (classOf[IllegalStateException].getName, Some(classOf[IllegalStateException].getName))
    )
  }

  test("a response the codec cannot read is AnswerNotDecoded, with the codec's checked exception as its cause") {
    val client = plain.answeredFrom(RecordedCallList.of(recorded("ask", "not a string")))

    val thrown = thrownBy(client.ask(Ask("where")))

    assertEquals(
      (thrown.getClass.getName, thrown.getCause.getClass.getName),
      (classOf[AnswerNotDecoded].getName, classOf[NotJson].getName)
    )
  }

  test("a response the codec cannot read fails the Future of a method that returns one with AnswerNotDecoded") {
    val client = async.answeredFrom(RecordedCallList.of(recorded("ask", "not a string")))

    val answer = client.ask(Ask("where"))

    assertEquals(answer.value.map(_.failed.get.getClass.getName), Some(classOf[AnswerNotDecoded].getName))
  }

  test("a request the codec cannot write is RequestNotEncoded, and the recording is not asked") {
    val calls = RecordedCallList.of(recorded("send", "\"sent\""))

    val thrown = thrownBy(plain.answeredFrom(calls).send(Unwritable("this")))

    assertEquals((thrown.getClass.getName, calls.asked), (classOf[RequestNotEncoded].getName, Nil))
  }

  test("no value of a request or a response is in the message of what a failed call throws") {
    val client = plain.answeredFrom(RecordedCallList.of(recorded("ask", canary)))

    val messages = List(thrownBy(client.send(Unwritable(canary))), thrownBy(client.ask(Ask("where")))).map(_.getMessage)

    assert(!messages.exists(_.contains(canary)), messages)
  }

  test("two clients of one fake answer from their own runs") {
    val first = plain.answeredFrom(RecordedCallList.of(recorded("ask", "\"one\"")))
    val second = plain.answeredFrom(RecordedCallList.of(recorded("ask", "\"two\"")))

    val answers = (second.ask(Ask("which")), first.ask(Ask("which")))

    assertEquals(answers, (Told("two"), Told("one")))
  }

  test("a fake equals only itself and names its trait as text") {
    val client = plain.answeredFrom(RecordedCallList.of())
    val other = plain.answeredFrom(RecordedCallList.of())

    assertEquals(
      (client == client, client == other, client.hashCode == client.hashCode, client.toString),
      (true, false, true, "fake replay.kit.PlainClient")
    )
  }

  test("a method two parent traits declare is one call") {
    val calls = RecordedCallList.of(recorded("ask", "\"here\""))
    val client = Fake.of[TwoParentsClient]("svc", codec).answeredFrom(calls)

    val told = (client: SecondParent).ask(Ask("where"))

    assertEquals((told, calls.asked.map(_.operation)), (Told("here"), List("ask")))
  }

  test("a method that narrows the return type of a parent's is one call, read as the narrower type") {
    val calls = RecordedCallList.of(recorded("ask", "\"here\""), recorded("ask", "\"there\""))
    val client = Fake.of[NarrowingClient]("svc", codec).answeredFrom(calls)

    val told = (client.ask(Ask("where")), (client: WideClient).ask(Ask("where")))

    assertEquals(told, (Told("here"), Told("there"): Any))
  }

  test("a member one parent declares and another implements runs the implementing code and is no call") {
    val calls = RecordedCallList.of()
    val client = Fake.of[ImplementedElsewhereClient]("svc", codec).answeredFrom(calls)

    val names = (client.name, (client: Named).name, (client: NamedQuota).name)

    assertEquals((names, calls.asked), (("quota", "quota", "quota"), Nil))
  }

  private val refusals = List[(String, Class[_ <: Refused], () => Any)](
    ("a class that is not a trait", classOf[NotATrait], () => Fake.of[NotAClient]("svc", codec)),
    ("a trait with a field", classOf[TraitHasFields], () => Fake.of[FieldClient]("svc", codec)),
    ("a method that returns Future[Int]", classOf[ErasedType], () => Fake.of[CountingClient]("svc", codec)),
    ("a method with a type parameter", classOf[ErasedType], () => Fake.of[GenericClient]("svc", codec)),
    ("two methods of one name", classOf[OverloadedMethod], () => Fake.of[OverloadedClient]("svc", codec)),
    (
      "two arguments of a Java interface compiled without parameter names",
      classOf[UnnamedArguments],
      () => Fake.of[JavaClient]("svc", JsonCodec.of(JsonCodec.entry[String](identity, identity)))
    ),
    ("a symbolic method name", classOf[NotACallName], () => Fake.of[SymbolClient]("svc", codec)),
    ("a method name of eight hex digits", classOf[NotACallName], () => Fake.of[HexClient]("svc", codec)),
    ("a service that looks like an id", classOf[NotACallName], () => Fake.of[PlainClient]("order-2026", codec)),
    ("a return type without a codec", classOf[NoCodec], () => Fake.of[OptionClient]("svc", codec)),
    ("an argument type without a codec", classOf[NoCodec], () => Fake.of[LetterClient]("svc", codec)),
    (
      "an argument of type Any, whatever the codec supports",
      classOf[ErasedType],
      () => Fake.of[AnyArgumentClient]("svc", reflective)
    ),
    (
      "an argument whose type is a type parameter, whatever the codec supports",
      classOf[ErasedType],
      () => Fake.of[GenericArgumentClient]("svc", reflective)
    ),
    (
      "a by-name argument, whatever the codec supports",
      classOf[FunctionArgument],
      () => Fake.of[ByNameClient]("svc", reflective)
    )
  )

  for ((what, refusal, declare) <- refusals)
    test(s"$what is refused as ${refusal.getSimpleName}") {
      assertEquals(thrownBy(declare()).getClass.getName, refusal.getName)
    }
}
