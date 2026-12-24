package replay.tool.database

import io.circe.Printer

/** How the tool writes JSON, in an answer of the API and in a stored report alike. */
object JsonStyle:

  /** A field with no value is left out, never written as null. The samples in `contract/` are written this way. */
  val printer: Printer = Printer.noSpaces.copy(dropNullValues = true)
