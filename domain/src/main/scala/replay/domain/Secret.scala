package replay.domain

/** A password or a key. It does not print, so it cannot reach a log by way of the settings or options that hold it. */
final case class Secret(value: String):
  override def toString: String = "Secret(not shown)"
