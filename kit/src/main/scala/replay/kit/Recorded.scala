package replay.kit

import replay.adapter.RecordedCalls

import scala.concurrent.ExecutionContext

/** One recorded run as an adapter sees it: where its clients get their answers and where its `Future`s run. The kit
  * makes one per run; it is valid for that run only.
  */
final class Recorded private[kit] (calls: RecordedCalls, context: ExecutionContext) {

  /** Give this to the handler and its collaborators, with `import recorded.executionContext`. It runs every task on the
    * thread of the run, in the order the tasks were given.
    */
  implicit val executionContext: ExecutionContext = context

  /** This run's client of a fake the adapter declared. */
  def apply[T](fake: Fake[T]): T = fake.answeredFrom(calls)

  /** One recorded call made by hand, for a client that is no trait: write that client yourself and let it ask here. For
    * a trait with a method no fake can derive, [[HandWritten]] keeps the other methods derived. `service` and
    * `operation` must be constants.
    *
    * @param request
    *   the request as a JSON document, in the shape production recorded it
    * @param decode
    *   reads the recorded response
    * @throws AnswerNotDecoded
    *   when `decode` fails
    */
  def call[A](service: String, operation: String, request: String)(decode: String => A): A =
    Answer.decoded(calls.answer(service, operation, request))(decode)
}
