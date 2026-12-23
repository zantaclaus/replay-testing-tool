package replay.tool.images

import io.circe.Codec

import java.time.Instant

/** What the first layer of an image says, read without running any of its code.
  *
  * @param tag
  *   the `PR-<n>` tag the image was listed under
  * @param adapterApi
  *   the adapter-api version the image was built against
  * @param handlers
  *   the handlers the image holds, by name
  */
final case class Image(pin: ImagePin, tag: Option[String], builtAt: Instant, adapterApi: Int, handlers: List[String])
    derives Codec.AsObject
