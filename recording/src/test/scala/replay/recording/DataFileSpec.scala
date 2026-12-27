package replay.recording

import munit.FunSuite

class DataFileSpec extends FunSuite:

  private val folder = "task-runs-20261201-09/"

  private def listed(name: String, size: Long): DataFile.Listed =
    DataFile.Listed(folder + name, size, eTag = s"tag of $name")

  private def names(objects: (String, Long)*): List[String] =
    DataFile.inNameOrder(folder, objects.map(listed)).map(_.key.stripPrefix(folder))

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
    val files = DataFile.inNameOrder(folder, List(listed("part-b", 20), listed("_SUCCESS", 0), listed("part-a", 10)))

    assertEquals(
      files,
      List(
        DataFile(0, folder + "part-a", 10, eTag = "tag of part-a"),
        DataFile(1, folder + "part-b", 20, eTag = "tag of part-b")
      )
    )

  test("a folder with only names that are not data has no data files"):
    assertEquals(names("_SUCCESS" -> 0L, ".hidden" -> 3L), Nil)
