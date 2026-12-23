package replay.tool.speedtest

import replay.recording.RecordedRun

/** What a speed test keeps of the runs it read: how many, and their size as `RecordedRun.bytes` counts it. */
final case class RunCount(rows: Long, bytes: Long):

  def +(other: RunCount): RunCount = RunCount(rows + other.rows, bytes + other.bytes)

object RunCount:

  val none: RunCount = RunCount(rows = 0, bytes = 0)

  def of(run: RecordedRun): RunCount = RunCount(rows = 1, bytes = run.bytes)
