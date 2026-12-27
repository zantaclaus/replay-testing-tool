package replay.kit

import replay.adapter.RecordedCalls

import java.lang.reflect.Method

/** One client method as the recorded call `<service>.<operation>`. */
private[kit] final class Operation private (service: String, operation: String, request: Request, answer: Answer) {

  /** Asks the recording on the calling thread and returns what the method returns. */
  def call(calls: RecordedCalls, passed: Array[AnyRef]): AnyRef =
    answer.returned(calls.answer(service, operation, request.of(passed)))
}

private[kit] object Operation {

  /** @throws Refused
    *   `NotACallName`, or what `Request.of` and `Answer.of` refuse
    */
  def of(service: String, method: Method, codec: JsonCodec): Operation = {
    if (!CallNames.isName(method.getName)) throw new NotACallName(method.getName)
    new Operation(service, method.getName, Request.of(method, codec), Answer.of(method, codec))
  }
}
