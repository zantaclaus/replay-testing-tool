package replay.tool.speedtest

import cats.effect.std.Semaphore
import cats.effect.{IO, Resource}
import cats.syntax.all.*
import fs2.Stream
import replay.recording.DataFile
import replay.tool.settings.ByteSize.toBytes
import replay.tool.settings.SpeedTestSettings

/** The memory the S3 speed test may fill with files it holds whole. */
private[speedtest] object MemoryBudget:

  /** Reads every file with `read`, up to `filesAtOnce` at a time, and never while the files being read are larger
    * together than the budget. Ends at the first failure. A file larger than the whole budget could never be read, so
    * it fails the test before any file is.
    */
  def readAll(files: List[DataFile], settings: SpeedTestSettings)(
      read: DataFile => IO[Either[SpeedTestFailure, RunCount]]
  ): IO[Either[SpeedTestFailure, RunCount]] =
    val budget = settings.memoryBudget.toBytes
    if files.exists(_.size > budget) then IO.pure(Left(SpeedTestFailure.FileOverBudget))
    else
      Semaphore[IO](budget).flatMap: free =>
        def admitted(file: DataFile): Resource[IO, Unit] =
          Resource.makeFull[IO, Unit](poll => poll(free.acquireN(file.size)))(_ => free.releaseN(file.size))
        Stream
          .emits(files)
          .covary[IO]
          .parEvalMapUnordered(settings.filesAtOnce)(file => admitted(file).surround(read(file)))
          .takeThrough(_.isRight)
          .compile
          .toList
          .map(_.sequence.map(_.foldLeft(RunCount.none)(_ + _)))
