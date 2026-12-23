package replay.engine.lanes

/** Starts the engine's own threads. An exception that escapes one halts the JVM: the tool then fails the hours it holds
  * and starts a clean JVM, where a thread that died quietly would leave them waiting.
  */
private[engine] final class EngineThreads(halt: Int => Unit):

  def start(name: String)(body: => Unit): Thread =
    val thread = new Thread(() => body, name)
    thread.setDaemon(true)
    thread.setUncaughtExceptionHandler((_, _) => halt(EngineThreads.Failed))
    thread.start()
    thread

private[engine] object EngineThreads:
  val Failed = 1
