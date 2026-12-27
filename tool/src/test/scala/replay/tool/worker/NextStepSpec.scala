package replay.tool.worker

import munit.FunSuite
import replay.tool.worker.NextStep.{Claim, Held, Unbind, Wait}

class NextStepSpec extends FunSuite:

  private val nearlyRead = Held(solo = false, unread = Some(NextStep.RowGroupRuns - 1))
  private val farFromRead = Held(solo = false, unread = Some(NextStep.RowGroupRuns))
  private val notCounted = Held(solo = false, unread = None)
  private val solo = Held(solo = true, unread = Some(0))

  private def next(held: Held*) = NextStep.of(jvmLost = false, backingOff = false, held.toList, hoursInFlight = 3)

  test("an instance that holds nothing claims"):
    assertEquals(next(), Claim)

  test("an instance claims its next hour when less than a row group of the hours it holds is unread"):
    assertEquals(next(nearlyRead), Claim)

  test("an instance waits while a row group or more of the hours it holds is unread"):
    assertEquals(next(farFromRead), Wait)

  test("the unread runs of all the hours held count together"):
    val half = Held(solo = false, unread = Some(NextStep.RowGroupRuns / 2))

    assertEquals((next(half), next(half, half)), (Claim, Wait))

  test("an instance waits while the runs of an hour it holds are not counted yet"):
    assertEquals((next(notCounted), next(nearlyRead, notCounted)), (Wait, Wait))

  test("an instance that holds as many hours as it may waits, however little of them is unread"):
    val read = Held(solo = false, unread = Some(0))

    assertEquals(next(read, read, read), Wait)

  test("an instance that holds a solo hour claims nothing else"):
    assertEquals(next(solo), Wait)

  test("an instance whose replay JVM was lost waits for the hours it holds to end, and claims nothing"):
    assertEquals(NextStep.of(jvmLost = true, backingOff = false, List(nearlyRead), hoursInFlight = 3), Wait)

  test("an instance whose replay JVM was lost and that holds nothing unbinds"):
    assertEquals(NextStep.of(jvmLost = true, backingOff = false, Nil, hoursInFlight = 3), Unbind)

  test("an instance that backs off claims nothing, whether it holds hours or not"):
    def backingOff(held: Held*) = NextStep.of(jvmLost = false, backingOff = true, held.toList, hoursInFlight = 3)

    assertEquals((backingOff(), backingOff(nearlyRead)), (Wait, Wait))

  test("an instance that backs off still lets a lost replay JVM go"):
    assertEquals(NextStep.of(jvmLost = true, backingOff = true, Nil, hoursInFlight = 3), Unbind)

  test("every state has a next step that keeps the instance within its hours in flight"):
    val states =
      for
        jvmLost <- List(true, false)
        backingOff <- List(true, false)
        hoursInFlight <- 1 to 3
        count <- 0 to hoursInFlight
        held <- List(nearlyRead, farFromRead, notCounted, solo)
      yield (jvmLost, backingOff, List.fill(count)(held), hoursInFlight)

    val overclaims = states.filter: (jvmLost, backingOff, held, hoursInFlight) =>
      NextStep.of(jvmLost, backingOff, held, hoursInFlight) == Claim &&
        (jvmLost || backingOff || held.size >= hoursInFlight || held.exists(_.solo))

    assertEquals(overclaims, Nil)
