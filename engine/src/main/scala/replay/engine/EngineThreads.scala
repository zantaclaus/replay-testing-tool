package replay.engine

/** Starts the engine's own threads.
  *
  * @param failed
  *   told the name of a thread that an exception ended, and the exception. It has to halt the JVM: the tool then fails
  *   the hours it holds and starts a clean JVM, where a thread that died quietly would leave them waiting
  */
private[engine] final class EngineThreads(failed: (String, Throwable) => Unit):

  def start(name: String)(body: => Unit): Thread =
    val thread = new Thread(() => body, name)
    thread.setDaemon(true)
    thread.setUncaughtExceptionHandler((_, thrown) => failed(name, thrown))
    thread.start()
    thread
