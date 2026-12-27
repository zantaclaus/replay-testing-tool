package replay.kit

import replay.kit.RecordedCallList.Call

final case class Ask(text: String)
final case class Told(text: String)

/** A value the codec of the fixtures knows and fails to write. */
final case class Unwritable(text: String)

/** A value the codec of the fixtures has no entry for. */
final case class Letter(text: String)

object Fixtures {

  /** What the codec throws: checked and quoting the text it failed on, as the exceptions of a JSON library are. */
  final class NotJson(text: String) extends Exception(s"not a JSON string: $text")

  /** Writes an `Ask` and a `Told` as a JSON string of their text, and an `Int` as a JSON number. */
  val codec: JsonCodec = JsonCodec.of(
    JsonCodec.entry[Ask](ask => quoted(ask.text), json => Ask(unquoted(json))),
    JsonCodec.entry[Told](told => quoted(told.text), json => Told(unquoted(json))),
    JsonCodec.entry[Int](_.toString, _.toInt),
    JsonCodec.entry[Unwritable](unwritable => throw new NotJson(unwritable.text), Unwritable(_))
  )

  /** A recorded call to the service every fake of the tests is declared for. */
  def recorded(operation: String, response: String): Call = Call("svc", operation, response)

  /** What the code throws, whatever its class: munit's `intercept` leaves an `Error` and an interrupt alone. */
  def thrownBy(code: => Any): Throwable = {
    val thrown =
      try { code; None }
      catch { case caught: Throwable => Some(caught) }
    thrown.getOrElse(throw new AssertionError("nothing was thrown"))
  }

  private def quoted(text: String): String = s""""$text""""

  private def unquoted(json: String): String =
    if (json.length >= 2 && json.startsWith("\"") && json.endsWith("\"")) json.substring(1, json.length - 1)
    else throw new NotJson(json)
}
