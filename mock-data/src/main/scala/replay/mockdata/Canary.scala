package replay.mockdata

/** The marker every personal and free-text value of the mock data starts with. A test that finds it in a log, a
  * database or a report has found a recorded value where none may be.
  */
private[mockdata] object Canary:

  val Marker = "CANARY-"

  def mark(text: String): String = Marker + text
