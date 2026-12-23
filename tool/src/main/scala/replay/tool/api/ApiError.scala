package replay.tool.api

import io.circe.Codec

/** The body of every response that is not a success.
  *
  * @param field
  *   the request field or query parameter at fault, when there is one. A name, never what was sent in it
  */
final case class ApiError(error: ErrorWord, field: Option[String] = None) derives Codec.AsObject
