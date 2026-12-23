package replay.recording

import software.amazon.awssdk.core.exception.SdkException

import scala.util.control.NonFatal

/** Why the export could not be read. `exception` is the class name of what was thrown and nothing else of it: a message
  * from the Parquet reader may quote recorded bytes.
  */
enum ExportFailure(val retryable: Boolean):
  /** The hour's folder is missing or holds no data file. */
  case NoExport extends ExportFailure(retryable = false)

  /** A data file is not the Parquet the export schema describes: its footer, its columns or its pages. */
  case Unreadable(exception: String) extends ExportFailure(retryable = false)

  /** The bucket did not answer, not in time, or with an error. */
  case Transport(exception: String) extends ExportFailure(retryable = true)

object ExportFailure:

  private[recording] def catching[A](read: => A): Either[ExportFailure, A] =
    try Right(read)
    catch case NonFatal(thrown) => Left(of(thrown))

  // The Parquet reader wraps what its input stream throws, so an S3 failure may sit anywhere in the chain.
  private def of(thrown: Throwable): ExportFailure =
    causes(thrown)
      .collectFirst { case fromS3: SdkException => Transport(fromS3.getClass.getName) }
      .getOrElse(Unreadable(thrown.getClass.getName))

  private def causes(thrown: Throwable): List[Throwable] =
    List.unfold(Option(thrown))(_.map(current => (current, Option(current.getCause).filter(_ ne current))))
