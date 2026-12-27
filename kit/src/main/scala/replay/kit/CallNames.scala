package replay.kit

import java.util.regex.Pattern

/** The shape the tool asks of a service and an operation name: a letter or underscore, then up to 63 letters, digits,
  * underscores or hyphens, with no hyphen-separated part that starts with a digit or is eight or more hex digits. The
  * tool takes such a part for an id and refuses the call while a run is replayed; the kit refuses it when the fake is
  * declared.
  */
private[kit] object CallNames {

  private val shape = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]{0,63}")
  private val partOfAnId = Pattern.compile("[0-9].*|[0-9A-Fa-f]{8,}")

  def isName(text: String): Boolean =
    shape.matcher(text).matches && !text.split('-').exists(part => partOfAnId.matcher(part).matches)
}
