package replay.tool.settings

import cats.syntax.all.*
import replay.tool.settings.Environment.*

/** The thresholds of the sign-off checks. The report names each one it used. */
final case class SignOffSettings(maxErrorShare: Double, minFullDays: Int, maxGapLines: Int)

object SignOffSettings:

  private[settings] def read(env: Environment): Read[SignOffSettings] = (
    env.optional("SIGN_OFF_MAX_ERROR_SHARE", 0.01)(share),
    env.optional("SIGN_OFF_MIN_FULL_DAYS", 3)(wholeNumber(from = 0, to = 31)),
    env.optional("SIGN_OFF_MAX_GAP_LINES", 20)(wholeNumber(from = 0, to = 100_000))
  ).mapN(SignOffSettings.apply)
