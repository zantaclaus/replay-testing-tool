package replay.engine.lanes

import replay.adapter.{RecordedCalls, ReplayAdapter}
import replay.engine.calls.RunCalls
import replay.engine.EngineThreads
import replay.engine.compare.Rules
import replay.engine.hour.Batch
import replay.engine.image.LoadedAdapter
import replay.engine.verdict.{Outcome, ReplayableRun, RunResult, RunVerdict}

import java.util.concurrent.BlockingQueue
import java.util.concurrent.atomic.AtomicReference

/** Replays batches one run at a time on a thread and an adapter instance of its own. When a run times out, that thread
  * and its adapter are abandoned and the lane goes on, from the next run, with a new thread and a new instance.
  */
private[engine] final class Lane(
    number: Int,
    work: BlockingQueue[Batch],
    adapter: LoadedAdapter,
    threads: EngineThreads
):
  import Lane.ThreadFate

  private val rules = new Rules(adapter.description.rules)
  private val current = new AtomicReference(Option.empty[RunInFlight])
  @volatile private var warm = false

  def start(): Unit = startThread(resume = None)

  /** For the watchdog. When the run in flight is past its deadline and the watchdog wins it, the run is a timeout and
    * the lane is reset; the thread left behind is returned.
    */
  def timedOut(now: Long): Option[Thread] =
    current.get
      .filter(run => now - run.deadline >= 0 && run.decide())
      .map: run =>
        current.set(None)
        val calls = run.calls.close()
        run.batch.hour.record(run.positioned, RunVerdict.of(run.run.output, Outcome.TimedOut, calls, rules))
        run.thread.interrupt()
        startThread(resume = Some(Cursor(run.batch, run.index + 1)))
        run.thread

  private final case class Cursor(batch: Batch, from: Int)

  private def startThread(resume: Option[Cursor]): Unit =
    val _ = threads.start(s"lane-$number"):
      makeThreadOurs()
      val instance =
        try Some(adapter.make())
        catch case _: Throwable => None
      makeThreadOurs()
      var cursor = resume.getOrElse(Cursor(work.take(), 0))
      while replayRest(instance, cursor) == ThreadFate.GoesOn do cursor = Cursor(work.take(), 0)

  /** Replays what is left of a batch, up to its end or the end of its hour, unless a run times out first. */
  private def replayRest(instance: Option[ReplayAdapter[?]], cursor: Cursor): ThreadFate =
    val batch = cursor.batch
    var index = cursor.from
    var fate = ThreadFate.GoesOn
    while fate == ThreadFate.GoesOn && index < batch.runs.size && !batch.hour.isOver do
      fate = replay(instance, batch, index)
      index += 1
    if fate == ThreadFate.GoesOn then batch.hour.batchDone()
    fate

  private def replay(instance: Option[ReplayAdapter[?]], batch: Batch, index: Int): ThreadFate =
    val positioned = batch.runs(index)
    ReplayableRun.of(positioned.run, adapter.description) match
      case Left(reason) =>
        batch.hour.record(positioned, RunResult.without(reason))
        ThreadFate.GoesOn
      case Right(run) =>
        warmUp(instance, batch, index, run) match
          case ThreadFate.Abandoned => ThreadFate.Abandoned
          case ThreadFate.GoesOn =>
            batch.hour.runStarting()
            handOver(instance, batch, index, run) match
              case None => ThreadFate.Abandoned
              case Some(result) =>
                batch.hour.record(positioned, result)
                ThreadFate.GoesOn

  // The lane's first run is replayed once with its result dropped, so class loading and first-time initialisation are
  // not counted against any run. It is watched like any other: a warm-up that hangs is that run's timeout. An
  // abandoned thread never says the lane is cold: by then that is for the thread that has the lane to know.
  private def warmUp(instance: Option[ReplayAdapter[?]], batch: Batch, index: Int, run: ReplayableRun): ThreadFate =
    if warm then ThreadFate.GoesOn
    else
      handOver(instance, batch, index, run) match
        case None => ThreadFate.Abandoned
        case Some(_) =>
          warm = true
          ThreadFate.GoesOn

  /** The run's result, or nothing when the watchdog took the run: it is then recorded as a timeout. */
  private def handOver(
      instance: Option[ReplayAdapter[?]],
      batch: Batch,
      index: Int,
      run: ReplayableRun
  ): Option[RunResult] =
    val calls = new RunCalls(run.calls, rules)
    val deadline = System.nanoTime() + batch.hour.runTimeLimit.toNanos
    val inFlight = new RunInFlight(batch, index, run, calls, deadline, Thread.currentThread)
    current.set(Some(inFlight))
    val outcome = instance.fold(Outcome.AdapterNotMade)(Lane.outcome(_, run.input, calls))
    Option.when(inFlight.decide()):
      current.set(None)
      makeThreadOurs()
      RunVerdict.of(run.output, outcome, calls.close(), rules)

  /** Undoes what handler code may have done to the lane's thread: an interrupt it left would end the lane's next wait
    * or the next run's, and the next run looks its classes up through the context class loader. Called only while the
    * watchdog has no run of this thread to interrupt.
    */
  private def makeThreadOurs(): Unit =
    val _ = Thread.interrupted()
    Thread.currentThread.setContextClassLoader(adapter.loader)

private object Lane:

  /** What a run leaves of the thread that replayed it. The watchdog gives the lane of a run that timed out to a new
    * thread, and the old one must then touch nothing of the lane again.
    */
  private enum ThreadFate:
    case GoesOn, Abandoned

  private def outcome[I](adapter: ReplayAdapter[I], input: String, calls: RecordedCalls): Outcome =
    try
      val decoded = adapter.input(input)
      try Outcome.Returned(Option(adapter.replay(decoded, calls)))
      catch case thrown: Throwable => Outcome.Threw(thrown)
    catch case _: Throwable => Outcome.InputThrew
