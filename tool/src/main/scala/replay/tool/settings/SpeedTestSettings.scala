package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

/** The speed test's S3 read: files decoded in memory at once, and the bytes they may have together.
  *
  * @param memoryBudget
  *   counts a file as large as it is in the bucket. While it is decoded it takes up to twice that: the file, and the
  *   reader's copy of the part being decoded
  */
final case class SpeedTestSettings(memoryBudget: ByteSize, filesAtOnce: Int)

object SpeedTestSettings:

  /** What is used of the heap when nothing is set, unless a quarter of the heap is less. */
  private val Default = ByteSize.megabytes(128)

  /** @param heap
    *   the tool's own heap. The files are decoded in it, so a budget of a quarter of it is half of it in use
    */
  private[settings] def read(env: Environment, heap: ByteSize): Read[SpeedTestSettings] =
    val memoryBudget = env
      .optional("SPEED_TEST_MEMORY_BUDGET", Ordering[ByteSize].min(Default, heap.quarter))(
        size(atLeast = ByteSize.megabytes(1))
      )
      .andThen: budget =>
        if Ordering[ByteSize].lteq(budget, heap.quarter) then budget.validNec
        else SettingsError("SPEED_TEST_MEMORY_BUDGET", "must be at most a quarter of the heap of the tool").invalidNec
    (memoryBudget, env.optional("SPEED_TEST_FILES_AT_ONCE", 4)(wholeNumber(from = 1, to = 64)))
      .mapN(SpeedTestSettings.apply)
