package replay.tool.speedtest

import cats.data.EitherT
import cats.effect.IO
import cats.syntax.all.*
import org.typelevel.log4cats.slf4j.Slf4jLogger
import replay.domain.Hour
import replay.recording.{DataFile, Export, ExportFailure, RunReader}
import replay.tool.settings.SpeedTestSettings
import replay.tool.speedtest.SpeedTestStep.{Decode, Download, ListFiles}

import scala.util.Using

/** The speed test's read of one hour from the bucket. Each file is downloaded whole and decoded from memory, so the
  * download and the decoding are timed apart. This is the one place recorded bytes enter the tool's process; they are
  * counted and dropped.
  */
private[speedtest] object S3Read:

  private val logger = Slf4jLogger.getLogger[IO]

  def measure(exported: Export, settings: SpeedTestSettings)(hour: Hour): IO[Measurement] =
    StepClock.measure: clock =>
      val counted =
        for
          files <- EitherT(clock.time(ListFiles)(reading(exported.dataFiles(hour))))
          counted <- EitherT(MemoryBudget.readAll(files, settings)(count(exported, clock)))
        yield counted
      counted.value

  private def count(exported: Export, clock: StepClock)(file: DataFile): IO[Either[SpeedTestFailure, RunCount]] =
    val counted =
      for
        bytes <- EitherT(clock.time(Download)(reading(exported.download(file))))
        counted <- EitherT(clock.time(Decode)(reading(decode(file, bytes))))
      yield counted
    counted.value

  private def decode(file: DataFile, bytes: Array[Byte]): Either[ExportFailure, RunCount] =
    RunReader
      .inMemory(file, bytes)
      .flatMap: reader =>
        Using.resource(reader):
          _.readAll.foldLeft(RunCount.none.asRight[ExportFailure]): (counted, batch) =>
            (counted, batch).mapN((sum, runs) => runs.foldLeft(sum)((sum, found) => sum + RunCount.of(found.run)))

  private def reading[A](read: => Either[ExportFailure, A]): IO[Either[SpeedTestFailure, A]] =
    IO.interruptible(read)
      .flatMap:
        case Right(value) => IO.pure(Right(value))
        case Left(ExportFailure.NoExport) => IO.pure(Left(SpeedTestFailure.NoExport))
        case Left(ExportFailure.Unreadable(exception)) => failed(SpeedTestFailure.UnreadableExport, exception)
        case Left(ExportFailure.Transport(exception)) => failed(SpeedTestFailure.BucketUnreachable, exception)

  /** The page shows the failure's word alone, so the class of what was thrown is logged. */
  private def failed(failure: SpeedTestFailure, exception: String): IO[Either[SpeedTestFailure, Nothing]] =
    logger.warn(s"the S3 speed test failed: ${failure.word}: $exception").as(Left(failure))
