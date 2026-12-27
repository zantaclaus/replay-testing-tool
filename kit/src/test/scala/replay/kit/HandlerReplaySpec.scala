package replay.kit

import munit.FunSuite
import replay.adapter.{CoverageScope, Rule}
import replay.kit.Fixtures.{codec, recorded, thrownBy, NotJson}
import replay.kit.HandlerReplaySpec._
import replay.kit.RecordedCallList.Asked

import scala.concurrent.Future

class HandlerReplaySpec extends FunSuite {

  /** Replays the same forty runs, each from a recording of its own; returns each output with the calls it asked. */
  private def fortyRuns(adapter: RelayReplay): List[(String, List[Asked])] =
    (1 to 40).toList.map { number =>
      val calls = RecordedCallList.of((1 to 3).map(part => recorded("ask", s""""$number.$part"""")): _*)
      (adapter.replay(Ask(s"run $number"), calls), calls.asked)
    }

  test("the description is what the contract's methods return") {
    val adapter = new DescribedReplay

    assertEquals(
      (adapter.handler(), adapter.states(), adapter.rules(), adapter.taskTypes(), adapter.coverage()),
      (
        "allocate-order",
        java.util.Set.of("ALLOCATED", "REJECTED"),
        java.util.List.of(traceId),
        java.util.Set.of("allocate", "reallocate"),
        CoverageScope.packages("com.example.allocation")
      )
    )
  }

  test("task types and coverage default as the contract says, and there are no rules") {
    val adapter = new RelayReplay

    assertEquals(
      (adapter.taskTypes(), adapter.coverage(), adapter.rules()),
      (java.util.Set.of("relay"), CoverageScope.packages("replay.kit"), java.util.List.of[Rule]())
    )
  }

  test("the input is read with the codec") {
    assertEquals(new RelayReplay().input("\"where\""), Ask("where"))
  }

  test("an input the codec cannot read throws the codec's own exception") {
    val thrown = thrownBy(new RelayReplay().input("not a string"))

    assertEquals(thrown.getClass.getName, classOf[NotJson].getName)
  }

  test("replay returns the handler's output as the codec writes it") {
    val calls = RecordedCallList.of(recorded("ask", "\"a\""), recorded("ask", "\"b\""), recorded("ask", "\"c\""))

    val output = new RelayReplay().replay(Ask("where"), calls)

    assertEquals(output, "\"a+b+c\"")
  }

  test("a handler that returns no Future is replayed through Future.successful") {
    val calls = RecordedCallList.of(recorded("ask", "\"here\""))

    val output = new PlainReplay().replay(Ask("where"), calls)

    assertEquals((output, calls.asked), ("\"HERE\"", List(Asked("svc", "ask", "\"where\""))))
  }

  test("a handler whose Future fails makes replay throw that exception") {
    val thrown = thrownBy(new RelayReplay().replay(Ask("where"), RecordedCallList.of()))

    assertEquals(thrown.getClass.getName, classOf[RecordedCallList.Unrecorded].getName)
  }

  test("two runs on one adapter share nothing: each asks its own recording and returns its own output") {
    val adapter = new RelayReplay
    val first = RecordedCallList.of(List("a", "b", "c").map(part => recorded("ask", s""""$part"""")): _*)
    val second = RecordedCallList.of(List("x", "y", "z").map(part => recorded("ask", s""""$part"""")): _*)

    val outputs = (adapter.replay(Ask("one"), first), adapter.replay(Ask("two"), second))

    assertEquals(
      (outputs, first.asked.map(_.request), second.asked.map(_.request)),
      (
        ("\"a+b+c\"", "\"x+y+z\""),
        List("\"one 1\"", "\"one 2\"", "\"one 3\""),
        List("\"two 1\"", "\"two 2\"", "\"two 3\"")
      )
    )
  }

  test("a run that failed leaves nothing behind for the next run on the same adapter") {
    val adapter = new RelayReplay
    thrownBy(adapter.replay(Ask("one"), RecordedCallList.of(recorded("ask", "\"a\""))))
    val calls = RecordedCallList.of(recorded("ask", "\"x\""), recorded("ask", "\"y\""), recorded("ask", "\"z\""))

    val output = adapter.replay(Ask("two"), calls)

    assertEquals((output, calls.neverAsked), ("\"x+y+z\"", Nil))
  }

  for (
    (what, adapter) <- List[(String, () => Any)](
      ("input", () => new NoInputCodecReplay),
      ("output", () => new NoOutputCodecReplay)
    )
  )
    test(s"an $what class without a codec refuses the adapter as NoCodec when it is made") {
      assertEquals(thrownBy(adapter()).getClass.getName, classOf[NoCodec].getName)
    }

  test("an input and an output with type arguments are read and written with the entries for those types") {
    val adapter = new ListsReplay

    val output = adapter.replay(adapter.input("[1,2]"), RecordedCallList.of())

    assertEquals(output, "[2,4]")
  }

  test("an adapter with a fake that cannot be derived throws the refusal from its no-argument constructor") {
    val made = thrownBy(classOf[UnderivableFakeReplay].getConstructor().newInstance())

    assertEquals(made.getCause.getClass.getName, classOf[ErasedType].getName)
  }

  test("an adapter whose codec has two entries for one class throws DuplicateCodec from its constructor") {
    assertEquals(thrownBy(new DuplicateCodecReplay).getClass.getName, classOf[DuplicateCodec].getName)
  }

  test("the same runs give the same outputs and the same calls on one thread and on eight") {
    val onOneThread = fortyRuns(new RelayReplay)
    val onEightThreads = new Array[List[(String, List[Asked])]](8)

    val lanes = List.tabulate(8)(lane => new Thread(() => onEightThreads(lane) = fortyRuns(new RelayReplay)))
    lanes.foreach(_.start())
    lanes.foreach(_.join())

    assertEquals(onEightThreads.toList, List.fill(8)(onOneThread))
  }
}

object HandlerReplaySpec {

  private val traceId = Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per call")

  private def described(handler: String) = Description(handler, states = Set("ALLOCATED", "REJECTED"))

  private def unused: Future[Nothing] = Future.failed(new AssertionError("no run was expected"))

  /** Asks the client three times at once and joins the answers. */
  final class RelayReplay extends HandlerReplay[Ask, Told](described("relay"), codec) {
    private val client = fake[AsyncClient]("svc")

    protected def handle(input: Ask, recorded: Recorded): Future[Told] = {
      import recorded.executionContext
      val relay = recorded(client)
      Future
        .traverse(List(1, 2, 3))(part => relay.ask(Ask(s"${input.text} $part")))
        .map(answers => Told(answers.map(_.text).mkString("+")))
    }
  }

  /** A handler that returns no `Future`, over a client whose methods return none. */
  final class PlainReplay extends HandlerReplay[Ask, Told](described("plain"), codec) {
    private val client = fake[PlainClient]("svc")

    protected def handle(input: Ask, recorded: Recorded): Future[Told] =
      Future.successful(recorded(client).shout(input))
  }

  final class DescribedReplay
      extends HandlerReplay[Ask, Told](
        Description(
          handler = "allocate-order",
          states = Set("ALLOCATED", "REJECTED"),
          rules = List(traceId),
          taskTypes = Some(Set("allocate", "reallocate")),
          coverage = Some(CoverageScope.packages("com.example.allocation"))
        ),
        codec
      ) {
    protected def handle(input: Ask, recorded: Recorded): Future[Told] = unused
  }

  final class NoInputCodecReplay extends HandlerReplay[Letter, Told](described("letters"), codec) {
    protected def handle(input: Letter, recorded: Recorded): Future[Told] = unused
  }

  final class NoOutputCodecReplay extends HandlerReplay[Ask, Letter](described("letters"), codec) {
    protected def handle(input: Ask, recorded: Recorded): Future[Letter] = unused
  }

  private val numbers = JsonCodec.entry[List[Int]](
    _.mkString("[", ",", "]"),
    json => json.stripPrefix("[").stripSuffix("]").split(',').toList.map(_.toInt)
  )

  /** Doubles each number. */
  final class ListsReplay extends HandlerReplay[List[Int], List[Int]](described("lists"), JsonCodec.of(numbers)) {
    protected def handle(input: List[Int], recorded: Recorded): Future[List[Int]] =
      Future.successful(input.map(_ * 2))
  }

  final class UnderivableFakeReplay extends HandlerReplay[Ask, Told](described("counting"), codec) {
    private val client = fake[CountingClient]("svc")

    protected def handle(input: Ask, recorded: Recorded): Future[Told] = {
      import recorded.executionContext
      recorded(client).count(input).map(count => Told(count.toString))
    }
  }

  final class DuplicateCodecReplay
      extends HandlerReplay[Ask, Told](
        described("twice"),
        JsonCodec.of(JsonCodec.entry[Ask](_.text, Ask(_)), JsonCodec.entry[Ask](_.text, Ask(_)))
      ) {
    protected def handle(input: Ask, recorded: Recorded): Future[Told] = unused
  }
}
