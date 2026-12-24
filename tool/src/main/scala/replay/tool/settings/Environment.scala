package replay.tool.settings

import cats.data.{Validated, ValidatedNec}
import cats.syntax.all.*

import java.net.URI
import java.nio.file.{InvalidPathException, Path}
import scala.concurrent.duration.{DurationLong, FiniteDuration}
import scala.util.Try

private[settings] type Read[A] = ValidatedNec[SettingsError, A]

/** Reads a value from its text, or says what the text must be. The answer never repeats the text. */
private[settings] type Parser[A] = String => Either[String, A]

/** The process environment. A variable that is empty or blank counts as not set. */
private[settings] final class Environment(variables: Map[String, String]):

  def required[A](variable: String)(parser: Parser[A]): Read[A] =
    set(variable).fold(SettingsError(variable, "is not set").invalidNec)(parse(variable, parser))

  def optional[A](variable: String, default: A)(parser: Parser[A]): Read[A] =
    set(variable).fold(default.validNec)(parse(variable, parser))

  /** None when the variable is not set. */
  def ifSet[A](variable: String)(parser: Parser[A]): Read[Option[A]] =
    set(variable).traverse(parse(variable, parser))

  private def set(variable: String): Option[String] = variables.get(variable).map(_.trim).filter(_.nonEmpty)

  private def parse[A](variable: String, parser: Parser[A])(text: String): Read[A] =
    Validated.fromEither(parser(text)).leftMap(SettingsError(variable, _)).toValidatedNec

private[settings] object Environment:

  val text: Parser[String] = Right(_)

  val secret: Parser[Secret] = text => Right(Secret(text))

  val flag: Parser[Boolean] =
    case "true" => Right(true)
    case "false" => Right(false)
    case _ => Left("must be true or false")

  def wholeNumber(from: Int, to: Int): Parser[Int] = text =>
    text.toIntOption
      .filter(number => from <= number && number <= to)
      .toRight(s"must be a whole number from $from to $to")

  val share: Parser[Double] = text =>
    text.toDoubleOption.filter(number => 0 <= number && number <= 1).toRight("must be a number from 0 to 1")

  private val durationText = "([0-9]{1,9})(ms|s|m|h)".r

  /** A time longer than zero: a whole number and `ms`, `s`, `m` or `h`. */
  val duration: Parser[FiniteDuration] =
    case durationText(digits, unit) if digits.toLong > 0 =>
      val count = digits.toLong
      Right(unit match
        case "ms" => count.millis
        case "s" => count.seconds
        case "m" => count.minutes
        case "h" => count.hours)
    case _ => Left("must be a duration longer than zero, such as 500ms, 30s, 5m or 1h")

  def size(atLeast: ByteSize): Parser[ByteSize] = text =>
    ByteSize
      .parse(text)
      .filter(Ordering[ByteSize].gteq(_, atLeast))
      .toRight(s"must be a size of at least ${atLeast.toBytes} bytes, such as 512m or 2g")

  /** Where an HTTP service is, such as `http://registry:5000`. */
  val httpAddress: Parser[URI] = text =>
    Try(URI(text)).toOption
      .filter(uri => Set("http", "https").contains(uri.getScheme) && Option(uri.getHost).isDefined)
      .toRight("must be an address that starts with http:// or https://")

  /** Where a database is, such as `jdbc:postgresql://db:5432/replay`. */
  def jdbcAddress(database: String): Parser[String] = text =>
    val start = s"jdbc:$database://"
    Either.cond(
      text.startsWith(start) && text.length > start.length,
      text,
      s"must be an address that starts with $start"
    )

  val path: Parser[Path] = text =>
    try Right(Path.of(text)).filterOrElse(_.isAbsolute, "must be an absolute path")
    catch case _: InvalidPathException => Left("must be an absolute path")

  /** A name with no `/` at either end, such as a repository or a key prefix. */
  val name: Parser[String] = text =>
    Either.cond(
      "[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*".r.matches(text),
      text,
      "must be a name of letters, digits, . _ - and /"
    )
