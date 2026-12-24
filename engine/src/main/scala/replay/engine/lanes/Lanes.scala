package replay.engine.lanes

import replay.engine.EngineThreads
import replay.engine.hour.Batch
import replay.engine.image.LoadedAdapter

import java.util.concurrent.{ArrayBlockingQueue, BlockingQueue}

private[engine] object Lanes:

  /** Starts `count` lanes and their watchdog. The returned queue is what the lanes replay: bounded, so that the hours'
    * readers wait for the lanes and memory does not grow with an hour.
    *
    * @param exhausted
    *   called once, when more threads are abandoned to timeouts than there are lanes
    */
  def start(count: Int, adapter: LoadedAdapter, threads: EngineThreads, exhausted: () => Unit): BlockingQueue[Batch] =
    val work = new ArrayBlockingQueue[Batch](2 * count)
    val lanes = Vector.tabulate(count)(number => new Lane(number, work, adapter, threads))
    lanes.foreach(_.start())
    val _ = threads.start("watchdog")(new Watchdog(lanes, exhausted).watch())
    work
