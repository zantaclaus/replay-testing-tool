package replay.recording

import munit.FunSuite

class DataFileSpec extends FunSuite:

  private val folder = "task-runs-20261201-09/"

  private def names(objects: (String, Long)*): List[String] =
    DataFile.inNameOrder(folder, objects.map((name, size) => (folder + name, size))).map(_.key.stripPrefix(folder))

  test("a name starting with an underscore is not data"):
    assertEquals(names("_SUCCESS" -> 0L, "part-0.parquet" -> 10L), List("part-0.parquet"))

  test("a name starting with a dot is not data"):
    assertEquals(names(".part-0.parquet.crc" -> 12L, "part-0.parquet" -> 10L), List("part-0.parquet"))

  test("an underscore or a dot later in a name does not hide the file"):
    assertEquals(names("part_0.snappy.parquet" -> 10L), List("part_0.snappy.parquet"))

  test("the marker object of the folder itself is not data"):
    assertEquals(names("" -> 0L, "part-0.parquet" -> 10L), List("part-0.parquet"))

  test("data files come in name order whatever order they were listed in"):
    assertEquals(names("part-2" -> 1L, "part-0" -> 1L, "part-1" -> 1L), List("part-0", "part-1", "part-2"))

  test("a data file's index is its place in name order, counted without the names that are not data"):
    val files =
      DataFile.inNameOrder(folder, List(folder + "part-b" -> 20L, folder + "_SUCCESS" -> 0L, folder + "part-a" -> 10L))

    assertEquals(files, List(DataFile(0, folder + "part-a", 10L), DataFile(1, folder + "part-b", 20L)))

  test("a folder with only names that are not data has no data files"):
    assertEquals(names("_SUCCESS" -> 0L, ".hidden" -> 3L), Nil)
