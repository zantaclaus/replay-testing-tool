package replay.engine.fixture

import io.circe.parser.{decode, parse}
import io.circe.{Decoder, Json}
import replay.adapter.{RecordedCalls, ReplayAdapter, Rule}

import java.util.Objects
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.util.Try

/** A handler that does what its input says: it makes the calls listed there and returns their answers with `result`,
  * unless `ending` says it ends another way. A run recorded from it is a Match; a test changes the recording or the
  * input to get any other verdict.
  *
  * @param replays
  *   counts the runs handed to `replay`
  * @param ignoringInterrupts
  *   told the thread of a run that ends by `ignore interrupts`, when the run starts
  */
final class ScriptedAdapter(replays: AtomicInteger, ignoringInterrupts: Thread => Unit)
    extends ReplayAdapter[ScriptedAdapter.Script]:

  def this(replays: AtomicInteger) = this(replays, _ => ())

  def this() = this(new AtomicInteger)

  def handler: String = "scripted"

  def states: java.util.Set[String] = java.util.Set.of("DONE")

  def input(recordedInput: String): ScriptedAdapter.Script = decode[ScriptedAdapter.Script](recordedInput).toTry.get

  def replay(script: ScriptedAdapter.Script, calls: RecordedCalls): String =
    val _ = replays.incrementAndGet()
    def answer(ask: ScriptedAdapter.Ask) = parse(
      calls.answer(ask.service, ask.operation, ask.request.noSpaces)
    ).toTry.get
    val answers =
      if script.ending == "swallow" then script.ask.map(ask => Try(answer(ask)).getOrElse(Json.Null))
      else script.ask.map(answer)
    def returned = Json.obj("answers" -> Json.fromValues(answers), "result" -> script.result).noSpaces
    script.ending match
      case "throw" => throw new IllegalStateException(s"no quota for ${ScriptedAdapter.Canary}")
      case "garbage" => s"${ScriptedAdapter.Canary} is not JSON"
      case "null" => null
      case "hang" =>
        // Until it is interrupted.
        new CountDownLatch(1).await()
        "{}"
      case "ignore interrupts" =>
        ignoringInterrupts(Thread.currentThread)
        val until = System.nanoTime() + ScriptedAdapter.StubbornFor.toNanos
        while System.nanoTime() < until do
          try Thread.sleep(ScriptedAdapter.StubbornFor.toMillis)
          catch case _: InterruptedException => ()
        "{}"
      case "leave the thread changed" =>
        Thread.currentThread.setContextClassLoader(null)
        Thread.currentThread.interrupt()
        returned
      case "need the thread unchanged" =>
        if Thread.interrupted() then throw new InterruptedException
        Objects.requireNonNull(Thread.currentThread.getContextClassLoader)
        returned
      case _ => returned

  override def rules: java.util.List[Rule] = java.util.List.of(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per run"),
    Rule.expected("state:/result/renamed").approved("agreed with the owners"),
    Rule.expected("state:/result/rounded").proposed("waiting for finance"),
    Rule.mask("state:/result/never").approved("no run has it")
  )

object ScriptedAdapter:

  /** What a recorded value looks like in these tests. It must never leave the engine. */
  val Canary = "ada@example.com"

  /** How long a run that ignores interrupts goes on. */
  val StubbornFor: FiniteDuration = 8.seconds

  final case class Ask(service: String, operation: String, request: Json) derives Decoder

  final case class Script(ask: List[Ask], result: Json, ending: String) derives Decoder
