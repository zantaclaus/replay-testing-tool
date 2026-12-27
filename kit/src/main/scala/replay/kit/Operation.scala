package replay.kit

import replay.adapter.{Name, RecordedCalls}

/** One client method as the recorded call `<service>.<operation>`. */
private[kit] final class Operation private (service: String, operation: String, request: Request, answer: Answer) {

  /** Asks the recording on the calling thread and returns what the method returns. */
  def call(calls: RecordedCalls, passed: Array[AnyRef]): AnyRef =
    answer.returned(calls.answer(service, operation, request.of(passed)))
}

private[kit] object Operation {

  /** @param leftOut
    *   the classes whose arguments are no part of a request
    * @throws Refused
    *   `NotACallName`, or what `Request.of` and `Answer.of` refuse
    */
  def of(
      service: String,
      operation: String,
      client: ClientMethod,
      codec: JsonCodec,
      leftOut: Set[Class[_]]
  ): Operation = {
    if (!Name.isName(operation)) throw new NotACallName(operation)
    new Operation(service, operation, Request.of(client, codec, leftOut), Answer.of(client, codec))
  }
}
