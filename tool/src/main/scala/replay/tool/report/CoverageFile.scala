package replay.tool.report

import io.circe.Codec

/** The coverage of one source file.
  *
  * @param path
  *   the package path and the file name, such as `com/example/allocation/Allocator.scala`. Also the path of its source
  *   text
  * @param gaps
  *   the lines that did not fully run, as ranges in line order
  * @param coveredLines
  *   the lines that fully ran, as ranges in line order. With the gaps, every line of code in the file
  * @param sourceSkipped
  *   why the file's source text was not kept; none when it was
  */
final case class CoverageFile(
    path: String,
    lines: LineCounts,
    gaps: List[Gap],
    coveredLines: List[LineRange],
    sourceSkipped: Option[SourceSkip]
) derives Codec.AsObject
