package replay.tool

import ch.qos.logback.classic.pattern.ThrowableHandlingConverter
import ch.qos.logback.classic.spi.ILoggingEvent

/** All a log line shows of what was thrown: its class and the classes of its causes. A message may quote a row, a frame
  * or a file that was being read, and a recorded value must never reach the log.
  */
final class ThrownClasses extends ThrowableHandlingConverter:

  override def convert(event: ILoggingEvent): String =
    val classes = List.unfold(Option(event.getThrowableProxy)): thrown =>
      thrown.map(proxy => (proxy.getClassName, Option(proxy.getCause)))
    if classes.isEmpty then "" else classes.mkString(" [", " caused by ", "]")
