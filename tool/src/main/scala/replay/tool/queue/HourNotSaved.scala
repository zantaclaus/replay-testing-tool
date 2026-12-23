package replay.tool.queue

/** The database refused to save an hour, and nothing of it was stored. Only the SQL state is kept: the driver's own
  * message quotes the rows it was writing, run ids among them.
  */
final class HourNotSaved(val sqlState: String) extends RuntimeException(s"hour not saved (SQL state $sqlState)")
