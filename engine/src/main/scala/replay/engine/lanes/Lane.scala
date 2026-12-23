package replay.engine.lanes

import replay.adapter.{RecordedCalls, ReplayAdapter}
import replay.engine.calls.RunCalls
import replay.engine.compare.Rules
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
      Thread.currentThread.setContextClassLoader(adapter.loader)
      val instance =
        try Some(adapter.make())
        catch case _: Throwable => None
      var cursor = resume.getOrElse(Cursor(work.take(), 0))
      while finished(instance, cursor) do cursor = Cursor(work.take(), 0)

  /** Replays what is left of a batch. False when a run timed out: the batch and the lane are then another thread's. */
  private def finished(instance: Option[ReplayAdapter[?]], cursor: Cursor): Boolean =
    val batch = cursor.batch
    val toTheEnd =
      Iterator
        .range(cursor.from, batch.runs.size)
        .forall(index => batch.hour.isOver || replayed(instance, batch, index))
    if toTheEnd then batch.hour.batchDone()
    toTheEnd

  private def replayed(instance: Option[ReplayAdapter[?]], batch: Batch, index: Int): Boolean =
    val positioned = batch.runs(index)
    ReplayableRun.of(positioned.run, adapter.description) match
      case Left(reason) =>
        batch.hour.record(positioned, RunResult.without(reason))
        true
      case Right(run) =>
        warmedUp(instance, batch, index, run) && {
          batch.hour.runStarting()
          val result = handedOver(instance, batch, index, run)
          result.foreach(batch.hour.record(positioned, _))
          result.isDefined
        }

  // The lane's first run is replayed once with its result dropped, so class loading and first-time initialisation are
  // not counted against any run. It is watched like any other: a warm-up that hangs is that run's timeout.
  private def warmedUp(instance: Option[ReplayAdapter[?]], batch: Batch, index: Int, run: ReplayableRun): Boolean =
    warm || {
      val inTime = handedOver(instance, batch, index, run).isDefined
      warm = inTime
      inTime
    }

  /** The run's result, or nothing when the watchdog took the run: it is then recorded as a timeout. */
  private def handedOver(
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
      RunVerdict.of(run.output, outcome, calls.close(), rules)

private object Lane:

  private def outcome[I](adapter: ReplayAdapter[I], input: String, calls: RecordedCalls): Outcome =
    try
      val decoded = adapter.input(input)
      try Outcome.Returned(Option(adapter.replay(decoded, calls)))
      catch case thrown: Throwable => Outcome.Threw(thrown)
    catch case _: Throwable => Outcome.InputThrew
