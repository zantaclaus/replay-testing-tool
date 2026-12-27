package replay.engine.hour

import replay.domain.Hour
import replay.protocol.HourFailure
import replay.recording.{ExportFailure, PositionedRun}

import java.util.concurrent.BlockingQueue

/** What an hour's reader thread does: reads the hour a batch at a time and hands each to the lanes as it is decoded. It
  * holds one row group and blocks while the lanes are busy. Anything it throws halts the JVM, so an hour is never left
  * waiting for runs that will not come.
  */
private[engine] object HourReader:

  def read(
      hour: HourInFlight,
      turn: Turns#Turn,
      source: Hour => Either[ExportFailure, HourRuns],
      work: BlockingQueue[Batch]
  ): Unit =
    try
      source(hour.attempt.hour) match
        case Left(failure) => fail(hour, failure)
        case Right(runs) =>
          try
            hour.counted(runs.total)
            feed(hour, turn, runs.batches, work)
            hour.allRead()
          finally runs.close()
    // Only a cancelled hour's reader is interrupted, and nothing is owed for a cancelled hour.
    catch case _: InterruptedException => ()
    finally turn.done()

  /** Hands over batch after batch, until the hour is over: a batch that cannot be read fails it. */
  private def feed(
      hour: HourInFlight,
      turn: Turns#Turn,
      batches: Iterator[Either[ExportFailure, Vector[PositionedRun]]],
      work: BlockingQueue[Batch]
  ): Unit =
    while !hour.isOver && batches.hasNext do
      batches.next() match
        case Left(failure) => fail(hour, failure)
        case Right(runs) =>
          turn.await()
          if !hour.isOver then
            hour.feeding()
            work.put(Batch(hour, runs))

  private def fail(hour: HourInFlight, failure: ExportFailure): Unit = failure match
    case ExportFailure.NoExport => hour.fail(HourFailure.NoExport, exception = None)
    case ExportFailure.Unreadable(exception) => hour.fail(HourFailure.UnreadableExport, Some(exception))
    case ExportFailure.Transport(exception) => hour.fail(HourFailure.BucketUnreachable, Some(exception))
