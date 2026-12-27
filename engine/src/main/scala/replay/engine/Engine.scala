package replay.engine

import replay.domain.Hour
import replay.engine.hour.{HourInFlight, HourReader, HourRuns, Turns}
import replay.engine.image.LoadedAdapter
import replay.engine.lanes.Lanes
import replay.protocol.{AttemptId, FromEngine, HourFailure, ToEngine}
import replay.recording.ExportFailure

import java.util.concurrent.ConcurrentHashMap

/** The replay JVM once it is ready: starts and cancels hours as the tool asks, and reports on those in flight.
  *
  * @param source
  *   opens an hour of the export
  * @param coverage
  *   reads the JaCoCo execution data recorded so far
  * @param stop
  *   ends the JVM with the given status, after what was sent has had the time to leave
  */
private[engine] final class Engine private (
    adapter: LoadedAdapter,
    lanes: Int,
    source: Hour => Either[ExportFailure, HourRuns],
    send: FromEngine => Unit,
    coverage: () => Option[Array[Byte]],
    threads: EngineThreads,
    stop: Int => Unit
):

  private final case class Flight(hour: HourInFlight, reader: Thread)

  private val inFlight = new ConcurrentHashMap[AttemptId, Flight]
  private val turns = new Turns
  private val work = Lanes.start(lanes, adapter, threads, () => lanesExhausted())

  def handle(frame: ToEngine): Unit = frame match
    case ToEngine.StartHour(attempt, runTimeLimit, maxNonMatchRuns) =>
      val hour = new HourInFlight(attempt, runTimeLimit, maxNonMatchRuns, send, coverage)
      val turn = turns.next()
      val reader = threads.start(s"reader-${attempt.hour.text}")(HourReader.read(hour, turn, source, work))
      val _ = inFlight.put(attempt, Flight(hour, reader))

    case ToEngine.CancelHour(attempt) =>
      Option(inFlight.remove(attempt)) match
        case None => send(FromEngine.HourCancelled(attempt))
        case Some(flight) =>
          flight.hour.cancel()
          flight.reader.interrupt()
          val _ = work.removeIf(_.hour eq flight.hour)

    case ToEngine.Shutdown => stop(ExitStatus.Stopped)

  private def reportProgress(): Unit =
    val _ = inFlight.values.removeIf(_.hour.isOver)
    inFlight.values.forEach(_.hour.reportProgress())

  private def lanesExhausted(): Unit =
    inFlight.values.forEach(_.hour.fail(HourFailure.LanesExhausted, exception = None))
    stop(ExitStatus.LanesExhausted)

private[engine] object Engine:

  private val ProgressEveryMillis = 1000L

  /** Starts the lanes, and the thread that reports progress about once a second: an hour whose runs are slow, or that
    * waits for its turn, still shows that it is alive. What the tool sends the next hour by, each hour reports itself.
    */
  def start(
      adapter: LoadedAdapter,
      lanes: Int,
      source: Hour => Either[ExportFailure, HourRuns],
      send: FromEngine => Unit,
      coverage: () => Option[Array[Byte]],
      threads: EngineThreads,
      stop: Int => Unit
  ): Engine =
    val engine = new Engine(adapter, lanes, source, send, coverage, threads, stop)
    val _ = threads.start("progress"):
      while true do
        Thread.sleep(ProgressEveryMillis)
        engine.reportProgress()
    engine
