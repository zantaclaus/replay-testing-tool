package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

/** The speed test's S3 read: files decoded in memory at once, and the bytes they may take together. */
final case class SpeedTestSettings(memoryBudget: ByteSize, filesAtOnce: Int)

object SpeedTestSettings:

  /** @param heap the tool's own heap: the files of the speed test are decoded in it */
  private[settings] def read(env: Environment, heap: ByteSize): Read[SpeedTestSettings] =
    val memoryBudget = env
      .optional("SPEED_TEST_MEMORY_BUDGET", ByteSize.megabytes(128))(size(atLeast = ByteSize.megabytes(1)))
      .andThen: budget =>
        if Ordering[ByteSize].lteq(budget, heap.half) then budget.validNec
        else SettingsError("SPEED_TEST_MEMORY_BUDGET", "must be at most half the heap of the tool").invalidNec
    (memoryBudget, env.optional("SPEED_TEST_FILES_AT_ONCE", 4)(wholeNumber(from = 1, to = 64)))
      .mapN(SpeedTestSettings.apply)
