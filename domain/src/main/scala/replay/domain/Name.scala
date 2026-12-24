package replay.domain

/** Tells a name that may be stored and shown (a field, a service, an operation) from a recorded value used as a map key
  * or a call name. A list index, an email or free text does not have the shape of a name. An id often has it, so a name
  * is also refused when one of its hyphen-separated parts starts with a digit or is eight or more hex digits: a UUID, a
  * hash, `ABC-123`. Known limit: a recorded value that is a plain word, such as a surname, passes for a name.
  */
private[domain] object Name:

  private val shape = "[A-Za-z_][A-Za-z0-9_-]{0,63}".r
  private val partOfAnId = "[0-9].*|[0-9A-Fa-f]{8,}".r

  /** What a rule pattern may name. Wider than `isName`: a pattern is written by hand and holds no recorded value. */
  def hasShape(text: String): Boolean = shape.matches(text)

  def isName(text: String): Boolean = hasShape(text) && !text.split('-').exists(partOfAnId.matches)
