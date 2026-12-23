package replay.tool.report

import io.circe.Codec
import io.circe.derivation.{Configuration, ConfiguredCodec}

/** Which lines of the code under test the replay ran. */
enum Coverage:
  /** The replay was started without coverage. */
  case Off

  /** Coverage was on, but not every hour finished and recorded data, or the data could not be analysed. A warning of
    * the report says which.
    */
  case NotMeasured

  /** @param files
    *   every file of the coverage scope, by path
    * @param skippedSources
    *   measured files whose source text was not kept, counted by reason
    */
  case Measured(lines: LineCounts, classes: Int, files: List[CoverageFile], skippedSources: List[SkippedSources])

object Coverage:
  private given Configuration = Words.configuration(discriminator = "status")
  given Codec.AsObject[Coverage] = ConfiguredCodec.derived
