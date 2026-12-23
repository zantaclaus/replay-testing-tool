package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.hour

import java.time.{Instant, LocalDate}

class HourSpec extends FunSuite:

  test("an hour is written as yyyyMMddHH"):
    assertEquals(Hour.parse("2026120109").map(_.text), Some("2026120109"))

  test("an hour knows its date and its hour of the day"):
    val nine = hour("2026120109")

    assertEquals(nine.date, LocalDate.of(2026, 12, 1))
    assertEquals(nine.hourOfDay, 9)

  for text <- List(
      "",
      "20261201",
      "202612010900",
      "2026120124",
      "2026023000",
      "2026130100",
      "20261201 9",
      "2026-12-01",
      "٢٠٢٦١٢٠١٠٩"
    )
  do
    test(s"'$text' is not an hour"):
      assertEquals(Hour.parse(text), None)

  test("the 29th of February is an hour only in a leap year"):
    assert(Hour.parse("2028022900").isDefined)
    assertEquals(Hour.parse("2026022900"), None)

  test("the export folder of an hour is <prefix>-<yyyyMMdd>-<HH>"):
    assertEquals(hour("2026120109").folder("task-runs"), "task-runs-20261201-09")

  test("an hour starts on the hour in Asia/Bangkok, seven hours ahead of UTC"):
    assertEquals(hour("2026120100").start, Instant.parse("2026-11-30T17:00:00Z"))

  test("a run recorded late in the UTC day belongs to the next Bangkok day"):
    assertEquals(Hour.at(Instant.parse("2026-12-01T17:30:00Z")), hour("2026120200"))

  test("a run recorded at the last millisecond of an hour still belongs to it"):
    assertEquals(Hour.at(Instant.parse("2026-12-01T02:59:59.999Z")), hour("2026120109"))

  test("the hour after 23 is hour 00 of the next day"):
    assertEquals(hour("2026123123").next, hour("2027010100"))

  test("a range holds both of its ends and every hour between"):
    assertEquals(
      hour("2026120122").to(hour("2026120201")).map(_.text),
      List("2026120122", "2026120123", "2026120200", "2026120201")
    )

  test("a range from an hour to itself is that one hour"):
    assertEquals(hour("2026120109").to(hour("2026120109")), List(hour("2026120109")))

  test("a range that ends before it starts is empty"):
    assertEquals(hour("2026120109").to(hour("2026120108")), Nil)

  test("hours sort by time"):
    val shuffled = List(hour("2026120200"), hour("2026113023"), hour("2026120109"))

    assertEquals(shuffled.sorted.map(_.text), List("2026113023", "2026120109", "2026120200"))

  test("a day is full when all of its 24 hours are there"):
    val december1st = hour("2026120100").to(hour("2026120123"))

    assertEquals(Hour.fullDays(december1st), Set(LocalDate.of(2026, 12, 1)))

  test("a day with 23 hours is not full"):
    val missingNoon = hour("2026120100").to(hour("2026120123")).filterNot(_ == hour("2026120112"))

    assertEquals(Hour.fullDays(missingNoon), Set.empty[LocalDate])

  test("24 hours that span two days make no full day"):
    val noonToNoon = hour("2026120112").to(hour("2026120211"))

    assertEquals(noonToNoon.size, 24)
    assertEquals(Hour.fullDays(noonToNoon), Set.empty[LocalDate])

  test("full days are counted among partial ones, and an hour given twice counts once"):
    val hours = hour("2026120120").to(hour("2026120403")) ++ hour("2026120200").to(hour("2026120205"))

    assertEquals(Hour.fullDays(hours), Set(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3)))
