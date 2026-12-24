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
) derives Codec.AsObject:

  /** The longest stretch of the file that did not fully run, in lines from its first to its last; 0 when every line
    * ran. Gaps with no covered line between them are one stretch, whatever their kind: only lines without code (blank
    * lines, comments, braces) lie between them, and those must not make a long untested stretch look like short ones.
    */
  def longestGap: Int =
    val stretches = gaps
      .map(_.lines)
      .foldLeft(List.empty[LineRange]):
        case (LineRange(first, last) :: earlier, next) if !coveredLines.exists(_.liesBetween(last, next.first)) =>
          LineRange(first, next.last) :: earlier
        case (earlier, next) => next :: earlier
    stretches.map(_.size).maxOption.getOrElse(0)
