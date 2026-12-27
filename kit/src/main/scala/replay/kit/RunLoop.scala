package replay.kit

import java.util.concurrent.{ExecutionException, LinkedBlockingQueue}
import scala.concurrent.{BlockContext, CanAwait, ExecutionContext, Future}
import scala.util.{Failure, Success, Try}
import scala.util.control.ControlThrowable

/** The `ExecutionContext` of one run: every task runs on the thread that called `run`, one after the other, in the
  * order the tasks were given. The same run therefore does the same things in the same order every time, whatever the
  * number of lanes.
  *
  * It has no thread and no timer of its own. Its limits follow from that:
  *   - Code that takes another `ExecutionContext`, such as `ExecutionContext.global`, runs outside the loop and in no
  *     fixed order.
  *   - `Await` and `blocking` inside a task first run what is queued, so a task may wait for a `Future` of the same
  *     loop. Each such wait nests in the one before it, so some hundreds of tasks that wait at once exhaust the stack.
  *   - Such a wait runs only what is queued when it starts. A wait inside a task for a `Future` whose last step is a
  *     task that another thread gives the loop later does not end before its own timeout or the thread's interrupt.
  *   - A wait that does not go through `Await` or `blocking` (a latch, a `java.util.concurrent.Future`) for work of the
  *     same loop never ends, and neither does a wait for a `Future` that nothing completes. Both end when the thread is
  *     interrupted, which in a replay is the tool's time limit.
  *   - A loop is of one run. A handler or a client kept from one run to the next still holds the loop of the run it was
  *     made in, which runs nothing more: a task given to it is refused.
  */
final class RunLoop private () extends ExecutionContext with BlockContext {

  private val tasks = new LinkedBlockingQueue[Runnable]

  @volatile private var ended = false

  /** Queues the task; the thread that called `run` runs it. May be called from any thread.
    *
    * @throws java.lang.IllegalStateException
    *   when the run has ended, since nothing would run the task. A `Future` made with the loop then fails with it.
    */
  def execute(task: Runnable): Unit = {
    if (ended) throw new IllegalStateException("the run of this ExecutionContext has ended")
    tasks.put(task)
  }

  /** Drops the failure of a callback nobody waits for, as production does once it has logged it: such a failure does
    * not change what the handler returns.
    */
  def reportFailure(cause: Throwable): Unit = ()

  /** Runs every queued task and then the wait, so that waiting for a `Future` of this loop is no deadlock. */
  def blockOn[A](thunk: => A)(implicit permission: CanAwait): A = {
    var next = tasks.poll()
    while (next != null) {
      next.run()
      next = tasks.poll()
    }
    thunk
  }

  private def finish[A](work: Future[A]): A = {
    var result = Option.empty[Try[A]]
    work.onComplete(tried => result = Some(tried))(this)
    while (result.isEmpty || !tasks.isEmpty) tasks.take().run()
    result.get match {
      case Success(value) => value
      case Failure(failure) => throw RunLoop.unboxed(failure)
    }
  }

  private def end(): Unit = {
    ended = true
    tasks.clear()
  }
}

object RunLoop {

  /** Starts the work on the calling thread and returns its value once its `Future` is complete and no task is left, so
    * work that was started and not chained into the result has run too.
    *
    * @param start
    *   begins the work with the loop as its `ExecutionContext`
    * @throws java.lang.Throwable
    *   what `start` threw, the failure of its `Future` as the same object, or what a task threw outside a `Future`
    * @throws java.lang.InterruptedException
    *   when the thread is interrupted, which is how a wait that nothing else ends is ended
    */
  def run[A](start: ExecutionContext => Future[A]): A = {
    val loop = new RunLoop
    try BlockContext.withBlockContext(loop)(loop.finish(start(loop)))
    finally loop.end()
  }

  /** A `Future` wraps an `Error`, an `InterruptedException` and a `ControlThrowable` thrown in a task into an
    * `ExecutionException`. The run fails with what was thrown, since a report names a failure by its class.
    */
  private def unboxed(failure: Throwable): Throwable = failure match {
    case boxed: ExecutionException =>
      boxed.getCause match {
        case thrown @ (_: Error | _: InterruptedException | _: ControlThrowable) => thrown
        case _ => boxed
      }
    case other => other
  }
}
