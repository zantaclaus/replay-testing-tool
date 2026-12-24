package replay.engine.lanes

import replay.engine.calls.RunCalls
import replay.engine.hour.Batch
import replay.engine.verdict.ReplayableRun
import replay.recording.PositionedRun

import java.util.concurrent.atomic.AtomicBoolean

/** A run while the adapter has it: run `index` of `batch`, on `thread`, until `deadline` on the nano clock. */
private[engine] final class RunInFlight(
    val batch: Batch,
    val index: Int,
    val run: ReplayableRun,
    val calls: RunCalls,
    val deadline: Long,
    val thread: Thread
):

  private val decided = new AtomicBoolean(false)

  def positioned: PositionedRun = batch.runs(index)

  /** The lane and the watchdog race to call this. True for the one that records the run's result. */
  def decide(): Boolean = decided.compareAndSet(false, true)
