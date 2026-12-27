package replay.kit

import replay.kit.Fixtures.codec

import scala.concurrent.{Future, Promise}

/** An adapter that the engine's tests load and replay as an image's: it returns in upper case what its client is told.
  * Of an input that says "wait" the `Future` is never completed, so nothing but the run time limit ends that run.
  */
final class WaitingReplay extends HandlerReplay[Ask, Told](Description("waiting", states = Set("DONE")), codec) {

  private val client = fake[AsyncClient]("svc")

  protected def handle(input: Ask, recorded: Recorded): Future[Told] = {
    import recorded.executionContext
    if (input.text == "wait") Promise[Told]().future
    else recorded(client).ask(input).map(told => Told(told.text.toUpperCase))
  }
}
