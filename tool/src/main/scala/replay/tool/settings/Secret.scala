package replay.tool.settings

/** A password or a key. It does not print, so it cannot reach a log by way of a settings value. */
final case class Secret(value: String):
  override def toString: String = "Secret(not shown)"
