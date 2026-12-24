package replay.mockdata

import munit.FunSuite
import replay.domain.Hour
import replay.mockdata.Fixtures.*

class HourRunsSpec extends FunSuite:

  test("the same seed and hour give the same runs"):
    assertEquals(runsOf(afternoon).map(run => shown(run.row)), runsOf(afternoon).map(run => shown(run.row)))

  test("another seed gives other runs"):
    assertNotEquals(
      runsOf(afternoon, seed = 43).map(run => shown(run.row)),
      runsOf(afternoon).map(run => shown(run.row))
    )

  test("another hour gives other runs, not the same ones at another time"):
    val oneHour = runsOf(night).map(_.row.run.runId).toSet
    val theNext = runsOf(night.next).map(_.row.run.runId).toSet

    assertEquals(oneHour.intersect(theNext), Set.empty)

  test("an hour from 00 to 05 holds only whole allocate-order runs, whatever the mix"):
    for hourOfDay <- 0 to Mix.LastCleanHourOfDay do
      val runs = runsOf(hour(f"20261201$hourOfDay%02d"), peak = 5_000)

      assert(runs.forall(_.planted.isInstanceOf[Planted.Allocation]))
      assertEquals(runs.map(_.row.run.taskType).distinct, Vector("allocate-order"))

  test("an hour after 05 holds every planted kind next to the clean runs"):
    val kinds = runsOf(afternoon).map(_.planted.word.takeWhile(_ != ':')).toSet

    assertEquals(kinds, RunKind.values.map(_.word).toSet)

  test("planted kinds are a small part of an hour under the default mix"):
    val runs = runsOf(afternoon, peak = 20_000, mix = Mix.default)
    val clean = runs.count(_.planted.isInstanceOf[Planted.Allocation])

    assert(clean > runs.size * 0.95, s"$clean of ${runs.size} runs are clean")
    assert(clean < runs.size)

  test("every run is recorded inside its hour, in the order of the rows"):
    val recordedAt = runsOf(afternoon).map(_.row.run.recordedAt)

    assert(recordedAt.forall(at => !at.isBefore(afternoon.start) && at.isBefore(afternoon.next.start)))
    assertEquals(recordedAt, recordedAt.sorted)

  test("run ids are unique within an hour"):
    val runIds = runsOf(afternoon).map(_.row.run.runId)

    assertEquals(runIds.distinct.size, runIds.size)

  test("every personal field and every note carries the canary, and no run id does"):
    val rows = runsOf(afternoon).map(_.row)
    val personal = rows.flatMap(row => List(row.person.memberId, row.person.name, row.person.email, row.note))

    assert(personal.forall(_.startsWith(Canary.Marker)))
    assert(!rows.exists(_.run.runId.contains(Canary.Marker)))

  test("some inputs carry the canary in a free-text field of their own"):
    val inputs = runsOf(afternoon).flatMap(_.row.run.input).map(new String(_))

    assert(inputs.exists(_.contains(s""""deliveryNote":"${Canary.Marker}""")))

  test(
    "a run of an unknown state, a malformed input, a null column or a dropped call is otherwise a whole allocate-order run"
  ):
    val runs = runsOf(afternoon)

    def recorded(word: String) = runs.filter(_.planted.word.startsWith(word)).map(_.row.run)
    assert(recorded("unknown-state").forall(_.state == "CANCELLED"))
    assert(recorded("malformed-input").forall(run => io.circe.parser.parse(text(run.input)).isLeft))
    assert(
      recorded("null-column:input").forall(run => run.input.isEmpty && run.calls.isDefined && run.output.isDefined)
    )
    assert(
      recorded("null-column:calls").forall(run => run.input.isDefined && run.calls.isEmpty && run.output.isDefined)
    )
    assert(
      recorded("null-column:output").forall(run => run.input.isDefined && run.calls.isDefined && run.output.isEmpty)
    )
    assert(
      List("unknown-state", "malformed-input", "null-column", "dropped-call")
        .flatMap(recorded)
        .forall(_.taskType == "allocate-order")
    )

  test("a clean hour reaches every state and every branch of the handler's stock, quota and discount rules"):
    val outputs = runsOf(hour("2026120105"), peak = 50_000).map(run => text(run.row.run.output))

    def reached(inOutput: String) = assert(outputs.exists(_.contains(inOutput)), s"no output holds $inOutput")
    List("ALLOCATED", "PARTIALLY_ALLOCATED", "BACKORDERED", "REJECTED").foreach(state =>
      reached(s""""state":"$state"""")
    )
    List("ALLOCATED", "BACKORDERED", "REJECTED").foreach(status => reached(s""""status":"$status""""))
    List("0", "0.02", "0.05", "0.07", "0.10", "0.12", "0.15").foreach(discount => reached(s""""discount":$discount,"""))
