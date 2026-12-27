package replay.protocol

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

/** A fault, and the class of the adapter that has it. A fault of the whole image names no class.
  *
  * @param thrown
  *   when the adapter threw: the class of what it threw. After `: ` follows the class that is missing when it is a
  *   `NoClassDefFoundError` or a `ClassNotFoundException`, and the class of its cause when it is an
  *   `ExceptionInInitializerError`. Never an exception's message
  */
final case class DescribeFailure(fault: AdapterFault, adapter: Option[String], thrown: Option[String] = None):

  /** One line: the fault's fixed word and the adapter's class, then in brackets what the adapter threw. */
  def text: String =
    (fault.word :: adapter.toList).mkString(": ") + thrown.fold("")(thrown => s" ($thrown)")

object DescribeFailure:
  given Codec[DescribeFailure] = Codec.from(
    Decoder.forProduct3("fault", "adapter", "thrown")(DescribeFailure.apply),
    Encoder
      .forProduct3("fault", "adapter", "thrown")((failure: DescribeFailure) =>
        (failure.fault, failure.adapter, failure.thrown)
      )
      .mapJson(_.dropNullValues)
  )
