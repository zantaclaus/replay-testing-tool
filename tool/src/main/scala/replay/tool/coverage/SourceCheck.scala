package replay.tool.coverage

import replay.tool.report.SourceSkip

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets.UTF_8

/** Decides whether the text of a source file may be kept. A file that may not is never held as text by anyone else. */
private[coverage] object SourceCheck:

  val maxBytes: Int = 512 * 1024
  val maxLineLength = 4096

  private val credentials = List(
    "-----BEGIN [A-Z0-9 ]+-----".r,
    "AKIA[0-9A-Z]{16}".r,
    // A name such as `apiKey`, `"api_key"` or `dbPassword`, an optional type, then a quoted value of 8 or more.
    """(?i)(password|secret|token|api[ _-]?key)\w*["']?(\s*:\s*[\w.\[\]]+)?\s*[:=]\s*["']+[^"'\r\n]{8,}["']""".r
  )

  def keptText(file: Array[Byte]): Either[SourceSkip, String] =
    for
      _ <- Either.cond(file.length <= maxBytes, (), SourceSkip.TooLarge)
      text <- decoded(file)
      _ <- Either.cond(text.linesIterator.forall(_.length <= maxLineLength), (), SourceSkip.LineTooLong)
      _ <- Either.cond(!credentials.exists(_.findFirstIn(text).isDefined), (), SourceSkip.LooksLikeCredential)
    yield text

  // The zero character is valid UTF-8 and still not text: Postgres stores no text that holds one.
  private def decoded(file: Array[Byte]): Either[SourceSkip, String] =
    try
      Right(UTF_8.newDecoder.decode(ByteBuffer.wrap(file)).toString)
        .filterOrElse(!_.contains('\u0000'), SourceSkip.NotUtf8)
    catch case _: CharacterCodingException => Left(SourceSkip.NotUtf8)
