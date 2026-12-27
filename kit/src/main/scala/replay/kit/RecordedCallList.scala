package replay.kit

import replay.adapter.{Name, RecordedCalls}

/** The recorded calls of one run, for a unit test of an adapter. A listed call answers once: the first one to the asked
  * service and operation that has not answered yet. Requests are kept and not compared, so assert on `asked`.
  */
final class RecordedCallList private (recorded: Seq[RecordedCallList.Call]) extends RecordedCalls {
  import RecordedCallList.{Asked, Call, Unrecorded}

  private var unanswered = recorded.toList
  private var requests = Vector.empty[Asked]

  /** The response of the next listed call to this service and operation.
    *
    * @throws RecordedCallList.Unrecorded
    *   when none is left
    * @throws NotACallName
    *   when the service or the operation is no name, which in a replay makes the run `unit failed`
    */
  def answer(service: String, operation: String, request: String): String = synchronized {
    List(service, operation).find(!Name.isName(_)).foreach(malformed => throw new NotACallName(malformed))
    requests :+= Asked(service, operation, request)
    val next = unanswered.indexWhere(call => call.service == service && call.operation == operation)
    if (next < 0) throw new Unrecorded(service, operation)
    val call = unanswered(next)
    unanswered = unanswered.patch(next, Nil, 1)
    call.response
  }

  /** Every call that was asked, answered or not, in the order asked. */
  def asked: List[Asked] = synchronized(requests.toList)

  /** The listed calls nothing asked for, in listed order. */
  def neverAsked: List[Call] = synchronized(unanswered)
}

object RecordedCallList {

  /** A call production made, with the response it got as a JSON document. */
  final case class Call(service: String, operation: String, response: String)

  /** A call the adapter made, with its request as a JSON document. */
  final case class Asked(service: String, operation: String, request: String)

  /** No listed call to this service and operation is left to answer. */
  final class Unrecorded(val service: String, val operation: String)
      extends RuntimeException(s"no recorded call left for $service.$operation")

  /** The recorded calls of one run, in the order production made them. */
  def of(recorded: Call*): RecordedCallList = new RecordedCallList(recorded)
}
