package replay.engine

import replay.adapter.AdapterApi
import replay.engine.hour.HourRuns
import replay.engine.image.{Adapters, CoverageDump, Image, ImageClassLoader, LoadedAdapter}
import replay.engine.wire.{FrameReader, FrameWriter}
import replay.protocol.{AdapterFault, DescribeFailure, FromEngine, Protocol, StartFailure, ToEngine}

import java.net.UnixDomainSocketAddress
import java.nio.channels.SocketChannel
import java.nio.file.Path
import scala.concurrent.duration.DurationInt

/** The replay JVM: bound to one image and one handler, it replays the hours its tool sends over the socket. It ends
  * only by halting, so no thread of the handler can keep it alive, and it never outlives the socket.
  */
private[engine] object ReplayMode:

  private val DrainDeadline = 5.seconds

  def run(socket: Path, imageFolder: Path, handler: String, lanes: Int, bucket: Bucket): Unit =
    val halt: Int => Unit = Runtime.getRuntime.halt
    val channel = SocketChannel.open(UnixDomainSocketAddress.of(socket))
    // Nothing can be sent about a writer that failed.
    val writer = FrameWriter.start(channel, new EngineThreads((_, _) => halt(ExitStatus.Failed)))
    def stop(status: Int): Unit =
      writer.drain(DrainDeadline)
      halt(status)
    def failed(thread: String, thrown: Throwable): Unit =
      try writer.sendLast(FromEngine.EngineFailed(thread, thrown.getClass.getName), DrainDeadline)
      finally halt(ExitStatus.Failed)
    try
      val handle: ToEngine => Unit = adapter(imageFolder, handler) match
        case Left(startFailed) =>
          writer.send(startFailed)
          untilShutdown(stop)
        case Right(loaded) =>
          val source = HourRuns.from(bucket.exported)
          val engine =
            Engine.start(loaded, lanes, source, writer.send, CoverageDump.read, new EngineThreads(failed), stop)
          writer.send(FromEngine.Ready(Protocol.Version, AdapterApi.VERSION))
          engine.handle
      FrameReader.readAll(channel)(handle)
      halt(ExitStatus.ConnectionEnded)
    catch case thrown: Throwable => failed("main", thrown)

  // After a failed start the JVM stays until it is told to go, so the tool reads the failure and not a lost process.
  private def untilShutdown(stop: Int => Unit): ToEngine => Unit =
    case ToEngine.Shutdown => stop(ExitStatus.Stopped)
    case _ => ()

  /** The adapter of `handler` in the image, or the `StartFailed` that says why no hour of the replay can be replayed.
    */
  def adapter(imageFolder: Path, handler: String): Either[FromEngine, LoadedAdapter] =
    def notLoaded(fault: DescribeFailure) = FromEngine.StartFailed(StartFailure.AdapterNotLoaded, Some(fault))
    for
      image <- Image
        .open(imageFolder)
        .toRight(notLoaded(DescribeFailure(AdapterFault.UnreadableImage, adapter = None)))
      _ <- Either.cond(
        image.manifest.adapterApi <= AdapterApi.VERSION,
        (),
        FromEngine.StartFailed(StartFailure.AdapterApiUnsupported, fault = None)
      )
      listed <- image.manifest.handlers
        .find(_.name == handler)
        .toRight(notLoaded(DescribeFailure(AdapterFault.NoAdapter, adapter = None)))
      loaded <- Adapters.load(ImageClassLoader(image.classPath), listed.adapter).left.map(notLoaded)
    yield loaded
