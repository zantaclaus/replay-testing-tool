package replay.engine.image

import io.circe.{Codec, Decoder, Encoder}
import replay.domain.Description

/** What `describe` writes: the adapters of an image or a class path, and everything wrong with them.
  *
  * @param adapterApi
  *   the version of the contract the handlers were built against
  */
final case class Described(adapterApi: Int, handlers: List[DescribedHandler], failures: List[DescribeFailure])
    derives Codec.AsObject

/** A handler, the class of its adapter, and what the adapter says about itself. */
final case class DescribedHandler(adapter: String, description: Description) derives Codec.AsObject

/** A fault, and the class of the adapter that has it. A fault of the whole image names no class. */
final case class DescribeFailure(fault: AdapterFault, adapter: Option[String])

object DescribeFailure:
  given Codec[DescribeFailure] = Codec.from(
    Decoder.forProduct2("fault", "adapter")(DescribeFailure.apply),
    Encoder
      .forProduct2("fault", "adapter")((failure: DescribeFailure) => (failure.fault, failure.adapter))
      .mapJson(_.dropNullValues)
  )
