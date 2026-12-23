package replay.tool.settings

/** What is wrong with one environment variable. It names the variable and never repeats its value. */
final case class SettingsError(variable: String, problem: String):
  def message: String = s"$variable $problem"
