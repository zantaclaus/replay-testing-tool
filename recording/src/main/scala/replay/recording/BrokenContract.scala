package replay.recording

/** A data file that Parquet can read and that is not the export [[ExportSchema]] describes. Its class is all that is
  * kept of an exception, so each case has one of its own.
  */
private[recording] sealed abstract class BrokenContract(message: String) extends RuntimeException(message)

private[recording] object BrokenContract:

  final class ColumnMissingOrOfAnotherType extends BrokenContract("a column the tool reads is missing or another type")

  final class NullInRequiredColumn extends BrokenContract("a run has no value in a column that every run has one in")
