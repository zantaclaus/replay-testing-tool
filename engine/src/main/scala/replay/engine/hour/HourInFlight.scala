package replay.engine.hour

import replay.engine.verdict.RunResult
import replay.protocol.{AttemptId, FromEngine, HourFailure, HourTimings}
import replay.recording.PositionedRun

import scala.concurrent.duration.{DurationLong, FiniteDuration}

/** One attempt at an hour while the engine holds it: what its runs add up to, and every frame about it. Once the
  * attempt is over (done, failed or cancelled) nothing more is sent for it.
  *
  * @param coverage
  *   reads the execution data recorded so far; `None` when there is none to read
  */
private[engine] final class HourInFlight(
    val attempt: AttemptId,
    val runTimeLimit: FiniteDuration,
    maxNonMatchRuns: Int,
    send: FromEngine => Unit,
    coverage: () => Option[Array[Byte]]
):

  private val startedAt = System.nanoTime()
  private val result = new HourResult(maxNonMatchRuns)
  private var runsTotal = 0L
  private var batchesFed = 0L
  private var batchesDone = 0L
  private var allFed = false
  private var finishing = false
  private var firstRunAt = Option.empty[Long]
  private var lastRunAt = Option.empty[Long]
  @volatile private var over = false

  def isOver: Boolean = over

  /** The reader knows how many runs the hour has. The tool is told at once: it sends the next hour by what is left of
    * this one, and an hour may be over before the next report by the clock.
    */
  def counted(runs: Long): Unit = synchronized:
    runsTotal = runs
    reportProgress()

  /** The reader is about to hand a batch to the lanes. */
  def feeding(): Unit = synchronized { batchesFed += 1 }

  /** The reader has nothing more to hand over. An hour that is over stays as it ended. */
  def allRead(): Unit = if completes { allFed = true } then finish()

  /** A lane has replayed a batch to its end. */
  def batchDone(): Unit = if completes { batchesDone += 1 } then finish()

  /** A lane is about to hand a run to the adapter, with the clock running. */
  def runStarting(): Unit = synchronized { firstRunAt = firstRunAt.orElse(Some(System.nanoTime())) }

  def record(run: PositionedRun, runResult: RunResult): Unit = synchronized:
    val now = System.nanoTime()
    firstRunAt = firstRunAt.orElse(Some(now))
    lastRunAt = Some(now)
    result.add(run, runResult)
    if result.counts.runs % HourInFlight.ProgressEveryRuns == 0 then reportProgress()

  def reportProgress(): Unit = synchronized:
    if !over then send(FromEngine.Progress(attempt, result.counts.runs, runsTotal))

  /** @param exception the class of what was thrown, when an exception is why */
  def fail(failure: HourFailure, exception: Option[String]): Unit = synchronized:
    if !over then end(FromEngine.HourFailed(attempt, failure, exception))

  /** Always acknowledged, also when the hour is already over: the tool waits for it. */
  def cancel(): Unit = synchronized(end(FromEngine.HourCancelled(attempt)))

  private def completes(update: => Unit): Boolean = synchronized:
    update
    val complete = allFed && batchesDone == batchesFed && !finishing && !over
    if complete then finishing = true
    complete

  // The lock is taken per frame and not for the whole of it: no lane holds a run of this hour any more, and a cancel
  // should wait for one frame at most.
  private def finish(): Unit =
    FromEngine.nonMatchRuns(attempt, result.nonMatchRuns).foreach(emit)
    val chunks = coverage().toList.flatMap(FromEngine.coverage(attempt, _))
    chunks.foreach(emit)
    val done = FromEngine.HourDone(attempt, result.counts, result.groups, result.ruleHits, chunks.size, timings)
    synchronized:
      if !over then end(done)

  private def timings: HourTimings =
    val firstRun = firstRunAt.getOrElse(System.nanoTime())
    HourTimings(waiting = (firstRun - startedAt).nanos, replaying = (lastRunAt.getOrElse(firstRun) - firstRun).nanos)

  private def emit(frame: FromEngine): Unit = synchronized:
    if !over then send(frame)

  private def end(last: FromEngine): Unit =
    over = true
    send(last)

private[engine] object HourInFlight:

  /** An hour also reports its progress each time this many more of its runs are replayed, so that the tool sees an hour
    * near its end however fast the lanes are. Well under a row group, which is how much of an hour the tool lets be
    * left when it sends the next.
    */
  val ProgressEveryRuns = 5_000L
