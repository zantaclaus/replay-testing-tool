package replay.tool.api

import io.circe.Printer

object JsonStyle:

  /** A field with no value is left out, never written as null. The samples in `contract/` are written this way. */
  val printer: Printer = Printer.noSpaces.copy(dropNullValues = true)
