package replay.tool

import cats.effect.{IO, Resource}
import cats.syntax.all.*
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

  /** Runs `io` while the tool logs at every level. */
  def during[A](io: IO[A]): IO[CapturedLogs[A]] = reading(logged => (io, logged).mapN(CapturedLogs(_, _)))

  /** Runs `test` while the tool logs at every level, and gives it a look at the lines logged so far. */
  def reading[A](test: IO[List[String]] => IO[A]): IO[A] =
    // An appender appends under its own lock.
    appender.use(captured => test(IO(captured.synchronized(captured.list.asScala.toList.map(line)))))

  private def logger(name: String) = LoggerFactory.getLogger(name).asInstanceOf[Logger]

  private val appender: Resource[IO, ListAppender[ILoggingEvent]] =
    val root = logger(org.slf4j.Logger.ROOT_LOGGER_NAME)
    val tool = logger("replay.tool")
    val attach = IO:
      val captured = ListAppender[ILoggingEvent]()
      val levelBefore = tool.getLevel
      captured.start()
      root.addAppender(captured)
      tool.setLevel(Level.TRACE)
      (captured, levelBefore)
    Resource
      .make(attach): (captured, levelBefore) =>
        IO:
          tool.setLevel(levelBefore)
          val _ = root.detachAppender(captured)
      .map((captured, _) => captured)

  private def line(event: ILoggingEvent): String =
    (event.getFormattedMessage +: Option(event.getThrowableProxy).map(_.getMessage).toList).mkString(" ")
