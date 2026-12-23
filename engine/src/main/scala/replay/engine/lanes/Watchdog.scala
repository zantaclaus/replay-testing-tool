package replay.engine.lanes

/** Enforces the run time limit, and counts the threads abandoned to it. A handler that ignores its interrupt keeps its
  * thread; when more such threads are alive than there are lanes the JVM is no longer worth keeping.
  */
private[engine] final class Watchdog(lanes: Vector[Lane], exhausted: () => Unit):

  def watch(): Unit =
    var abandoned = List.empty[Thread]
    while abandoned.size <= lanes.size do
      Thread.sleep(Watchdog.TickMillis)
      val now = System.nanoTime()
      abandoned = abandoned.filter(_.isAlive) ++ lanes.flatMap(_.timedOut(now))
    exhausted()

private object Watchdog:
  val TickMillis = 10L
