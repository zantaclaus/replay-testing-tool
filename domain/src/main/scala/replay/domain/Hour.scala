package replay.domain

import io.circe.{Codec, Decoder, Encoder}

import java.time.format.{DateTimeFormatter, ResolverStyle}
import java.time.{Instant, LocalDate, LocalDateTime, ZoneId}
import scala.util.Try

/** All runs recorded in one hour of the production zone. Written `yyyyMMddHH`, in a year from [[Hour.FirstYear]] to
  * [[Hour.LastYear]].
  */
final case class Hour private (date: LocalDate, hourOfDay: Int):

  def text: String = Hour.digits.format(date.atTime(hourOfDay, 0))

  /** The folder of this hour's export: `<prefix>-<yyyyMMdd>-<HH>`. */
  def folder(prefix: String): String = f"$prefix-${Hour.dayDigits.format(date)}-$hourOfDay%02d"

  def start: Instant = date.atTime(hourOfDay, 0).atZone(Hour.Zone).toInstant

  def next: Hour = Hour.of(date.atTime(hourOfDay, 0).plusHours(1))

  /** Every hour from this one to `last`, both included. Empty when `last` is earlier. */
  def to(last: Hour): List[Hour] =
    List.unfold(this)(hour => Option.when(Ordering[Hour].lteq(hour, last))((hour, hour.next)))

object Hour:

  val Zone: ZoneId = ZoneId.of("Asia/Bangkok")

  val HoursPerDay = 24

  /** Every year in which a run can have been recorded, and no more, so that a slip of the keyboard is not an hour. */
  val FirstYear = 2000
  val LastYear = 2999

  private val digits = DateTimeFormatter.ofPattern("uuuuMMddHH").withResolverStyle(ResolverStyle.STRICT)
  private val dayDigits = DateTimeFormatter.ofPattern("uuuuMMdd")
  private val tenDigits = "[0-9]{10}".r

  def parse(text: String): Option[Hour] =
    Option
      .when(tenDigits.matches(text))(text)
      .flatMap(valid => Try(LocalDateTime.parse(valid, digits)).toOption)
      .filter(time => FirstYear <= time.getYear && time.getYear <= LastYear)
      .map(of)

  private def of(time: LocalDateTime): Hour = Hour(time.toLocalDate, time.getHour)

  given Ordering[Hour] = Ordering.by(hour => (hour.date.toEpochDay, hour.hourOfDay))

  given Codec[Hour] = Codec.from(
    Decoder.decodeString.emap(text => parse(text).toRight("not an hour (yyyyMMddHH)")),
    Encoder.encodeString.contramap(_.text)
  )
