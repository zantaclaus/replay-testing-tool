package replay.recording

import munit.FunSuite

class RowSliceSpec extends FunSuite:

  private val threeRowGroups = Seq(10L, 10L, 5L)

  test("a whole file is one slice per row group, with nothing skipped"):
    assertEquals(
      RowSlice.cut(threeRowGroups, from = 0, count = 25),
      List(
        RowSlice(rowGroup = 0, skip = 0, rows = 10, firstRow = 0),
        RowSlice(rowGroup = 1, skip = 0, rows = 10, firstRow = 10),
        RowSlice(rowGroup = 2, skip = 0, rows = 5, firstRow = 20)
      )
    )

  test("a start inside a row group skips the rows before it and leaves out the row groups before that"):
    assertEquals(
      RowSlice.cut(threeRowGroups, from = 13, count = 12),
      List(
        RowSlice(rowGroup = 1, skip = 3, rows = 7, firstRow = 13),
        RowSlice(rowGroup = 2, skip = 0, rows = 5, firstRow = 20)
      )
    )

  test("a count that ends inside a row group takes only its first rows and leaves out the row groups after"):
    assertEquals(
      RowSlice.cut(threeRowGroups, from = 0, count = 12),
      List(
        RowSlice(rowGroup = 0, skip = 0, rows = 10, firstRow = 0),
        RowSlice(rowGroup = 1, skip = 0, rows = 2, firstRow = 10)
      )
    )

  test("rows inside one row group touch only that row group"):
    assertEquals(
      RowSlice.cut(threeRowGroups, from = 12, count = 3),
      List(RowSlice(rowGroup = 1, skip = 2, rows = 3, firstRow = 12))
    )

  test("a start on the first row of a row group skips nothing"):
    assertEquals(
      RowSlice.cut(threeRowGroups, from = 10, count = 1),
      List(RowSlice(rowGroup = 1, skip = 0, rows = 1, firstRow = 10))
    )

  test("a count past the end of the file stops at the last row"):
    assertEquals(
      RowSlice.cut(threeRowGroups, from = 22, count = Long.MaxValue),
      List(RowSlice(rowGroup = 2, skip = 2, rows = 3, firstRow = 22))
    )

  test("a start at or past the end of the file takes nothing"):
    assertEquals(RowSlice.cut(threeRowGroups, from = 25, count = 10), Nil)
    assertEquals(RowSlice.cut(threeRowGroups, from = 99, count = 10), Nil)

  test("a count of zero takes nothing"):
    assertEquals(RowSlice.cut(threeRowGroups, from = 3, count = 0), Nil)

  test("a file with no row group has nothing to take"):
    assertEquals(RowSlice.cut(Nil, from = 0, count = 10), Nil)

  test("the slices of any range hold exactly the rows asked for"):
    for
      from <- 0L to 25L
      count <- 0L to 26L
    do
      val taken =
        RowSlice.cut(threeRowGroups, from, count).flatMap(slice => slice.firstRow until slice.firstRow + slice.rows)
      assertEquals(taken, (from until (from + count).min(25L)).toList)
