package replay.domain

/** The shape of a name that may be stored and shown: a field, a service or an operation. A list index, an id or free
  * text does not have it, so a recorded value used as a map key or a call name cannot pass for a name. Known limit: a
  * recorded value that happens to look like an identifier does.
  */
private[domain] object Name:

  private val shape = "[A-Za-z_][A-Za-z0-9_-]{0,63}".r

  def isName(text: String): Boolean = shape.matches(text)
