package replay.engine.hour

import munit.FunSuite
import replay.recording.{DataFile, ExportFailure}

import scala.collection.mutable

class HourRunsSpec extends FunSuite:

  private val files = List.tabulate(3)(index => new DataFile(index, s"part-$index.parquet", size = 1000, eTag = "any"))

  test("when a data file of an hour cannot be opened, those opened before it are closed"):
    val opened = mutable.ListBuffer.empty[Int]
    val closed = mutable.ListBuffer.empty[Int]
    val unreadable = ExportFailure.Unreadable("java.lang.RuntimeException")

    val failed = HourRuns.openAll[AutoCloseable](files): file =>
      if file.index == 2 then Left(unreadable)
      else
        opened += file.index
        Right(() => closed += file.index: Unit)

    assertEquals(failed, Left(unreadable))
    assertEquals(opened.toList, List(0, 1))
    assertEquals(closed.toList, List(0, 1))
