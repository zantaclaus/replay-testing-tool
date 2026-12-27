package replay.kit

import replay.adapter.{CoverageScope, RecordedCalls, ReplayAdapter, Rule}

import java.util.Collections
import scala.concurrent.Future

/** The replay adapter of a handler written in Scala. Extend it in a class with a no-argument constructor, declare a
  * fake per client trait in a `val`, and write `handle`:
  *
  * {{{
  * final class AllocateOrderReplay
  *     extends HandlerReplay[Order, OrderAllocation](AllocateOrderReplay.description, AllocateOrderReplay.codec) {
  *
  *   private val quota = fake[QuotaClient]("quota")
  *
  *   protected def handle(order: Order, recorded: Recorded): Future[OrderAllocation] = {
  *     import recorded.executionContext
  *     new AllocateOrderHandler(recorded(quota)).handle(order)
  *   }
  * }
  * }}}
  *
  * An instance replays many runs, one at a time, and keeps nothing from one run to the next.
  *
  * @param description
  *   what the adapter says about its handler
  * @param codec
  *   reads the recorded input and writes the output; the fakes declared with `fake` use it too
  * @tparam I
  *   the handler's input
  * @tparam O
  *   the handler's output
  * @throws Refused
  *   `NoCodec` when the codec does not support `I` or `O`
  */
abstract class HandlerReplay[I, O](description: Description, codec: JsonCodec)(implicit
    inputManifest: Manifest[I],
    outputManifest: Manifest[O]
) extends ReplayAdapter[I] {

  private val inputType = Types.of(inputManifest)
  private val outputType = Types.of(outputManifest)
  List(inputType, outputType).find(!codec.supports(_)).foreach(needed => throw new NoCodec(needed))

  /** Runs the handler on the input of one recorded run. Build the handler here, with `recorded(fake)` for each of its
    * clients and `recorded.executionContext` for its `Future`s, so that nothing is shared between runs. A handler that
    * returns no `Future` is wrapped in `Future.successful`.
    *
    * @param input
    *   the recorded input, read with the codec
    * @param recorded
    *   the run: its recorded calls and the `ExecutionContext` to run on
    * @return
    *   the handler's output; a failed `Future` makes the run a new-path error named by the class of the failure
    */
  protected def handle(input: I, recorded: Recorded): Future[O]

  /** Declares a fake of a client trait with the adapter's codec. Call it in a `val` of the adapter, so that a trait no
    * fake can be derived for fails the image build.
    *
    * @param service
    *   the other service as production recorded it, a constant
    * @param operations
    *   the recorded operation of each method that production recorded under another name than the method's
    * @param leftOut
    *   the classes whose arguments are no part of a request, such as a request context the client takes implicitly. An
    *   `ExecutionContext` never is
    * @throws Refused
    *   as `Fake.of` does
    */
  protected final def fake[T: Manifest](
      service: String,
      operations: Map[String, String] = Map.empty,
      leftOut: Set[Class[_]] = Set.empty
  ): Fake[T] = Fake.of[T](service, codec, operations, leftOut)

  final def handler(): String = description.handler

  final def states(): java.util.Set[String] = javaSet(description.states)

  final override def taskTypes(): java.util.Set[String] = description.taskTypes.fold(super.taskTypes())(javaSet)

  final override def coverage(): CoverageScope = description.coverage.getOrElse(super.coverage())

  final override def rules(): java.util.List[Rule] =
    Collections.unmodifiableList(java.util.Arrays.asList(description.rules: _*))

  final def input(recordedInput: String): I = codec.read(recordedInput, inputType).asInstanceOf[I]

  final def replay(input: I, calls: RecordedCalls): String =
    codec.write(RunLoop.run(context => handle(input, new Recorded(calls, context))), outputType)

  private def javaSet(words: Set[String]): java.util.Set[String] = {
    val set = new java.util.LinkedHashSet[String]
    words.foreach(word => set.add(word))
    Collections.unmodifiableSet(set)
  }
}
