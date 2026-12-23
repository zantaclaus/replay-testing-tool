package replay.tool.coverage

import cats.effect.{IO, Resource}
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.{Level, Logger}
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory

import scala.jdk.CollectionConverters.*

/** @param logs
  *   every line logged meanwhile, with the message of what was thrown when a line carries one
  */
final case class CapturedLogs[A](result: A, logs: List[String])

object CapturedLogs:

  /** Runs `io` while the coverage package logs at every level. */
  def during[A](io: IO[A]): IO[CapturedLogs[A]] =
    appender.use(captured => io.map(CapturedLogs(_, captured.list.asScala.toList.map(line))))

  private def logger(name: String) = LoggerFactory.getLogger(name).asInstanceOf[Logger]

  private val appender: Resource[IO, ListAppender[ILoggingEvent]] =
    val root = logger(org.slf4j.Logger.ROOT_LOGGER_NAME)
    val coverage = logger("replay.tool.coverage")
    val attach = IO:
      val captured = ListAppender[ILoggingEvent]()
      val levelBefore = coverage.getLevel
      captured.start()
      root.addAppender(captured)
      coverage.setLevel(Level.TRACE)
      (captured, levelBefore)
    Resource
      .make(attach): (captured, levelBefore) =>
        IO:
          coverage.setLevel(levelBefore)
          val _ = root.detachAppender(captured)
      .map((captured, _) => captured)

  private def line(event: ILoggingEvent): String =
    (event.getFormattedMessage +: Option(event.getThrowableProxy).map(_.getMessage).toList).mkString(" ")
