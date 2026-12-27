package replay.domain

/** Tells a name that may be stored and shown (a field, a service, an operation) from a recorded value used as a map key
  * or a call name. A list index, an email or free text does not have the shape of a name. An id often has it, so a name
  * is also refused when one of its hyphen-separated parts starts with a digit or is eight or more hex digits: a UUID, a
  * hash, `ABC-123`.
  *
  * The shape is a guess, and it is wrong both ways:
  *   - a real name with such a part is taken for an id: `address-line-1`, `utf-8`, `charge-3ds`, `deadbeef`;
  *   - a recorded value with no such part passes for a name and is stored and shown. That is any key that starts with a
  *     letter: a plain word such as a surname, and ids such as `CANARY-a7f3`, `SKU_12345` or `user42`. Only a hyphen
  *     splits a name, so nothing joined by underscores is looked into.
  */
private[domain] object Name:

  private val shape = "[A-Za-z_][A-Za-z0-9_-]{0,63}".r
  private val partOfAnId = "[0-9].*|[0-9A-Fa-f]{8,}".r

  /** What a handler may be called. Wider than `isName`: that name is written by hand and holds no recorded value. */
  def hasShape(text: String): Boolean = shape.matches(text)

  /** What a path, a call and a rule pattern may name. The contract's `Name.isName` accepts exactly the same texts. */
  def isName(text: String): Boolean = hasShape(text) && !text.split('-').exists(partOfAnId.matches)
