package replay.tool

import ch.qos.logback.classic.joran.JoranConfigurator
import ch.qos.logback.classic.spi.{ILoggingEvent, LoggingEvent}
import ch.qos.logback.classic.{Level, Logger, LoggerContext}
import ch.qos.logback.core.ConsoleAppender
import munit.FunSuite

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8

/** The log lines of the running tool, as `logback.xml` writes them. */
class LogLineSpec extends FunSuite:

  private val context =
    val context = LoggerContext()
    val configurator = JoranConfigurator()
    configurator.setContext(context)
    configurator.doConfigure(getClass.getResource("/logback.xml"))
    context

  private val root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)
  private val encoder = root.getAppender("STDOUT").asInstanceOf[ConsoleAppender[ILoggingEvent]].getEncoder

  private def written(message: String, thrown: Option[Throwable] = None): String =
    val logger = context.getLogger("replay.tool.worker.Worker")
    val event = LoggingEvent(classOf[Logger].getName, logger, Level.WARN, message, thrown.orNull, Array.empty[AnyRef])
    String(encoder.encode(event), UTF_8)

  test("the tool logs at INFO"):
    assertEquals(root.getLevel, Level.INFO)

  test("a log line is the time in UTC, the level, the logger and the message"):
    val line = written("replay finalized")

    assert(
      line.matches(
        """\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z WARN  replay\.tool\.worker\.Worker replay finalized\n"""
      ),
      line
    )

  test("a message of several lines is written on one"):
    assertEquals(written("first\nsecond\r\nthird").count(_ == '\n'), 1)

  test("of what was thrown a line shows the class and the classes of its causes, and never a message"):
    val thrown = IllegalStateException("CANARY-outer", IOException("CANARY-inner"))
    val line = written("hour not saved", Some(thrown))

    assert(line.endsWith("hour not saved [java.lang.IllegalStateException caused by java.io.IOException]\n"), line)
    assert(!line.contains("CANARY-"), line)

  test("what was thrown adds no line of its own"):
    assertEquals(written("hour not saved", Some(IllegalStateException("CANARY"))).count(_ == '\n'), 1)
