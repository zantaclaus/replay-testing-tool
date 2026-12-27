package replay.recording

import munit.FunSuite
import replay.recording.Fixtures.json

import java.time.Instant

class RecordedRunSpec extends FunSuite:

  private val run = RecordedRun(
    runId = "run-1",
    taskType = "allocate-order",
    state = "ALLOCATED",
    recordedAt = Instant.EPOCH,
    input = json("{}"),
    calls = json("[]"),
    output = json("""{"a":1}""")
  )

  test("a run's bytes are the lengths of its strings and binaries, and 8 for the timestamp"):
    assertEquals(run.bytes, 5L + 14L + 9L + 8L + 2L + 2L + 7L)

  test("a run prints as its size, without anything that was recorded"):
    val canary = run.copy(runId = "CANARY-1", taskType = "CANARY-2", state = "CANARY-3", input = json("CANARY-4"))

    assertEquals(canary.toString, "RecordedRun(49 bytes)")

  test("a null column adds no bytes"):
    assertEquals(run.copy(calls = None, output = None).bytes, 5L + 14L + 9L + 8L + 2L)

  test("a string counts its UTF-8 bytes, not its characters"):
    assertEquals(run.copy(state = "จัดสรร").bytes - run.copy(state = "").bytes, 18L)

  test("an empty binary adds no bytes, like a null"):
    assertEquals(run.copy(input = json("")).bytes, run.copy(input = None).bytes)
