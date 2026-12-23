package replay.mockdata

import io.circe.Json
import io.circe.parser.parse
import munit.FunSuite
import replay.adapter.ReplayAdapter
import replay.mockdata.Fixtures.*
import replay.mockdata.PlantedChange.*
import replay.recording.RecordedRun

import java.net.{URL, URLClassLoader}
import java.nio.file.Path

/** The oracle never runs v2. This does, once, to hold the oracle's triggers against the code they describe. */
class OracleAgainstV2Spec extends FunSuite:

  // v2 has v1's classes under the same names, so the handler's classes are looked for in v2's folder first.
  private final class V2Classes(folder: URL) extends URLClassLoader(Array(folder), getClass.getClassLoader):
    override def loadClass(name: String, resolve: Boolean): Class[?] = getClassLoadingLock(name).synchronized:
      if name.startsWith("com.example.") then Option(findLoadedClass(name)).getOrElse(findClass(name))
      else super.loadClass(name, resolve)

  private val v2 = new V2Classes(Path.of(sys.props("replay.sampleHandlerV2")).toUri.toURL)
    .loadClass("com.example.allocation.AllocateOrderReplay")
    .getConstructor()
    .newInstance()
    .asInstanceOf[ReplayAdapter[?]]

  private val changedByV2 = Map("warehouseId" -> Rename, "total" -> Rounding, "status" -> Bug)

  /** The changes v2 shows on a run, found by replaying it. Anything else that differs fails the test. */
  private def shownByV2(run: RecordedRun): Set[PlantedChange] =
    try
      val recorded = parse(text(run.output)).toTry.get
      val replayed = parse(replayThrough(v2, run)).toTry.get
      val (recordedLines, replayedLines) = (lines(recorded), lines(replayed))
      val changes = recordedLines
        .zip(replayedLines)
        .flatMap: (was, is) =>
          changedByV2.collect { case (field, change) if was.get(field) != is.get(field) => change }
      assertEquals(withoutChangedFields(replayed), withoutChangedFields(recorded))
      changes.toSet
    catch case unrecorded: Unrecorded if unrecorded.call == "fraud.screen" => Set(Fraud)

  private def lines(output: Json): Vector[Map[String, Json]] =
    output.hcursor.downField("lines").values.get.toVector.map(_.asObject.get.toMap)

  private def withoutChangedFields(output: Json): Json =
    output.mapObject(
      _.mapValues(_.mapArray(_.map(_.mapObject(_.filterKeys(key => !changedByV2.contains(key) && key != "warehouse")))))
    )

  test("on every run of a clean hour, v2 shows the changes the oracle says it triggers and no other difference"):
    val runs = runsOf(hour("2026120105"), peak = 50_000)

    val disagreed = runs.filter: run =>
      val Planted.Allocation(planted) = run.planted: @unchecked
      // The fraud call ends the run where it is made, so what else it would have shown stays unseen.
      shownByV2(run.row.run) != (if planted(Fraud) then Set(Fraud) else planted)

    assertEquals(disagreed.map(_.row.run.runId), Vector.empty)

  test("that hour triggers each of the four changes, so each trigger was held against v2"):
    val triggered = runsOf(hour("2026120105"), peak = 50_000)
      .map(_.planted)
      .collect:
        case Planted.Allocation(changes) => changes

    assertEquals(triggered.flatten.toSet, PlantedChange.values.toSet)
    assert(triggered.exists(changes => changes(Bug) && changes(Rounding)), "no run combines the bug and the rounding")
