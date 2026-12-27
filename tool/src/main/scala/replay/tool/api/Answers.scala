package replay.tool.api

import cats.effect.IO
import io.circe.parser.decode
import io.circe.{CursorOp, Decoder, DecodingFailure, Encoder}
import org.http4s.circe.jsonEncoderWithPrinterOf
import org.http4s.{EntityEncoder, MediaType, Request, Response}
import replay.tool.database.JsonStyle

import java.nio.charset.StandardCharsets.UTF_8

/** How every route reads a request body and writes an answer. */
private[api] object Answers:

  /** No request of the API comes near this size. */
  val MaxBodyBytes: Int = 64 * 1024

  given [A: Encoder]: EntityEncoder[IO, A] = jsonEncoderWithPrinterOf(JsonStyle.printer)

  def failed(error: ErrorWord, field: Option[String] = None): IO[Response[IO]] =
    IO.pure(Response[IO](error.status).withEntity(ApiError(error, field)))

  /** Answers a request whose body reads as an `A`. A body that does not is an `invalid request`, and so is one that is
    * not sent as JSON: a browser asks first before it lets a page of another site send that. Of the reason only the
    * name of the field is kept, which comes from the decoder: the parser's own message may quote what was sent.
    */
  def reading[A: Decoder](request: Request[IO])(answer: A => IO[Response[IO]]): IO[Response[IO]] =
    if !request.contentType.exists(_.mediaType == MediaType.application.json) then failed(ErrorWord.InvalidRequest)
    else
      request.body
        .take(MaxBodyBytes + 1L)
        .compile
        .to(Array)
        .flatMap: bytes =>
          if bytes.length > MaxBodyBytes then failed(ErrorWord.InvalidRequest)
          else
            decode[A](String(bytes, UTF_8)) match
              case Right(body) => answer(body)
              case Left(failure: DecodingFailure) => failed(ErrorWord.InvalidRequest, fieldAtFault(failure))
              case Left(_) => failed(ErrorWord.InvalidRequest)

  private def fieldAtFault(failure: DecodingFailure): Option[String] =
    failure.history.collect { case CursorOp.DownField(name) => name }.lastOption
