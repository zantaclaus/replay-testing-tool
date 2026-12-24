package replay.engine.hour

import scala.collection.mutable

/** The order in which the hours' readers feed the lanes: the order the hours were started in, one reader at a time, so
  * the earlier hour is fed whole before the later one. Only the tail can overlap: the lanes replay an hour's last
  * batches beside the next hour's first ones, so with more than one lane a short later hour can end first.
  */
private[engine] final class Turns:

  private val order = mutable.Queue.empty[Turn]

  /** A place at the end of the line. */
  def next(): Turn = synchronized:
    val turn = new Turn
    order.enqueue(turn)
    turn

  final class Turn private[Turns] ():

    /** Blocks until every reader that came before is done. */
    def await(): Unit = Turns.this.synchronized:
      while !order.headOption.contains(this) do Turns.this.wait()

    def done(): Unit = Turns.this.synchronized:
      val _ = order.removeFirst(_ eq this)
      Turns.this.notifyAll()
