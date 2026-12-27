package replay.tool.speedtest

import cats.effect.testkit.TestControl
import cats.effect.{Deferred, IO, Ref}
import cats.syntax.all.*
import munit.CatsEffectSuite
import replay.recording.DataFile
import replay.tool.settings.{ByteSize, SpeedTestSettings}
import replay.tool.speedtest.SpeedTestFailure.{BucketUnreachable, FileOverBudget}

import scala.concurrent.duration.DurationInt

class MemoryBudgetSpec extends CatsEffectSuite:

  private val megabyte = 1024L * 1024

  private def settings(budgetMegabytes: Int, filesAtOnce: Int) =
    SpeedTestSettings(ByteSize.megabytes(budgetMegabytes), filesAtOnce)

  private def files(megabytes: Int*): List[DataFile] =
    megabytes.toList.zipWithIndex
      .map((size, index) => new DataFile(index, s"part-$index.parquet", size * megabyte, eTag = "any"))

  /** What was being read at one moment. */
  private final case class AtOnce(files: Int, bytes: Long):
    def and(file: DataFile): AtOnce = AtOnce(files + 1, bytes + file.size)
    def without(file: DataFile): AtOnce = AtOnce(files - 1, bytes - file.size)

  /** A read that takes a moment of the test's own clock, and remembers the most that was ever being read at once. */
  private final class WatchedRead(now: Ref[IO, AtOnce], most: Ref[IO, AtOnce]):
    def read(file: DataFile): IO[Either[SpeedTestFailure, RunCount]] =
      val entered = now
        .updateAndGet(_.and(file))
        .flatMap(seen => most.update(top => AtOnce(top.files.max(seen.files), top.bytes.max(seen.bytes))))
      (entered *> IO.sleep(20.millis)).guarantee(now.update(_.without(file))).as(Right(RunCount(1, file.size)))

    def mostAtOnce: IO[AtOnce] = most.get

  private val watchedRead: IO[WatchedRead] =
    (Ref.of[IO, AtOnce](AtOnce(0, 0)), Ref.of[IO, AtOnce](AtOnce(0, 0))).mapN(new WatchedRead(_, _))

  private def mostReadAtOnce(files: List[DataFile], settings: SpeedTestSettings): IO[AtOnce] =
    TestControl.executeEmbed:
      watchedRead.flatMap(watched => MemoryBudget.readAll(files, settings)(watched.read) *> watched.mostAtOnce)

  test("the files being read at once are never larger together than the budget"):
    mostReadAtOnce(files(60, 30, 50, 40, 10, 70, 20), settings(100, filesAtOnce = 4)).map: most =>
      assert(most.bytes <= 100 * megabyte, s"${most.bytes} bytes were being read at once")
      assert(most.files > 1, "the files were read one by one, so the budget was never tried")

  test("no more files are read at once than the setting allows, however much of the budget is free"):
    assertIO(mostReadAtOnce(files(1, 1, 1, 1, 1, 1, 1, 1), settings(100, filesAtOnce = 3)).map(_.files), 3)

  test("two files that fit the budget together are being read at the same time"):
    def readOnceBothStarted(started: Ref[IO, Int], both: Deferred[IO, Unit])(file: DataFile) =
      started.updateAndGet(_ + 1).flatMap(count => both.complete(()).whenA(count == 2)) *>
        both.get.timeout(10.seconds).as(Right(RunCount(1, file.size)))

    for
      started <- Ref.of[IO, Int](0)
      both <- Deferred[IO, Unit]
      counted <- MemoryBudget.readAll(files(40, 60), settings(100, filesAtOnce = 2))(readOnceBothStarted(started, both))
    yield assertEquals(counted.map(_.rows), Right(2L))

  test("a file larger than the budget fails the test with the words that name the setting"):
    val counted = MemoryBudget.readAll(files(10, 101, 10), settings(100, filesAtOnce = 2)): file =>
      IO.pure(Right(RunCount(1, file.size)))

    assertIO(counted, Left(FileOverBudget)) *>
      IO(assertEquals(FileOverBudget.word, "file larger than memory budget (SPEED_TEST_MEMORY_BUDGET)"))

  test("no file is read when one of them is larger than the budget"):
    for
      read <- Ref.of[IO, Int](0)
      _ <- MemoryBudget.readAll(files(10, 101, 10), settings(100, filesAtOnce = 2)): file =>
        read.update(_ + 1).as(Right(RunCount(1, file.size)))
      count <- read.get
    yield assertEquals(count, 0)

  test("a file exactly as large as the budget is read"):
    val counted = MemoryBudget.readAll(files(100), settings(100, filesAtOnce = 2)): file =>
      IO.pure(Right(RunCount(1, file.size)))

    assertIO(counted, Right(RunCount(1, 100 * megabyte)))

  test("the counts of all files are added up"):
    val counted = MemoryBudget.readAll(files(1, 2, 3), settings(100, filesAtOnce = 2)): file =>
      IO.pure(Right(RunCount(rows = 10, bytes = file.size)))

    assertIO(counted, Right(RunCount(rows = 30, bytes = 6 * megabyte)))

  test("the first file that fails ends the read with its failure"):
    val counted = MemoryBudget.readAll(files(1, 1, 1, 1), settings(100, filesAtOnce = 1)): file =>
      IO.pure(Either.cond(file.index != 1, RunCount(1, file.size), BucketUnreachable))

    assertIO(counted, Left(BucketUnreachable))
