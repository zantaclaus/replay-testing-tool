package replay.mockdata

import munit.FunSuite

class VolumeSpec extends FunSuite:

  private val hoursOfDay = 0 until 24

  test("the busiest hour of the busiest day holds the peak, and no hour holds more"):
    val fullest = hoursOfDay.map(Volume.runs(_, peak = 50_000, busyness = 1.0))

    assertEquals(fullest.max, 50_000)

  test("a night hour holds a small part of what an afternoon hour holds"):
    val night = Volume.runs(hourOfDay = 3, peak = 50_000, busyness = 0.5)
    val afternoon = Volume.runs(hourOfDay = 13, peak = 50_000, busyness = 0.5)

    assert(night * 10 < afternoon, s"$night runs at night, $afternoon in the afternoon")

  test("a busier day holds more runs in the same hour of the day"):
    assert(Volume.runs(10, 50_000, busyness = 0.1) < Volume.runs(10, 50_000, busyness = 0.9))

  test("every hour holds at least one run, however small the peak"):
    assertEquals(hoursOfDay.map(Volume.runs(_, peak = 1, busyness = 0.0)).min, 1)
