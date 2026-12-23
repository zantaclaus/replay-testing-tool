package replay.tool.report

import io.circe.syntax.*
import io.circe.derivation.{Configuration, ConfiguredCodec}
import io.circe.{Codec, Encoder}

/** One check of the sign-off, with what the replay reached and the threshold it was held against. */
enum SignOffCheck:
  case EveryHourFinished(finished: Int, total: Int)
  case ErrorShare(share: Double, atMost: Double)

  /** @param days dates of which all 24 hours finished */
  case FullDays(days: Int, atLeast: Int)
  case CoverageMeasured(measured: Boolean)

  /** @param longestGap in lines; none when coverage was not measured, which fails the check */
  case CoverageGaps(longestGap: Option[Int], atMost: Int)

  def passed: Boolean = this match
    case EveryHourFinished(finished, total) => finished == total
    case ErrorShare(share, atMost) => share <= atMost
    case FullDays(days, atLeast) => days >= atLeast
    case CoverageMeasured(measured) => measured
    case CoverageGaps(longestGap, atMost) => longestGap.exists(_ <= atMost)

object SignOffCheck:
  private given Configuration = Words.configuration(discriminator = "check")
  private val fields: Codec.AsObject[SignOffCheck] = ConfiguredCodec.derived

  /** `passed` is written out for readers, and on reading it is worked out again from the numbers. */
  given Codec.AsObject[SignOffCheck] = Codec.AsObject.from(
    fields,
    Encoder.AsObject.instance(check => fields.encodeObject(check).add("passed", check.passed.asJson))
  )
