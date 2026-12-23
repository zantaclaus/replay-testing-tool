package replay.engine

import replay.adapter.AdapterApi
import replay.engine.hour.HourRuns
import replay.engine.image.{Adapters, CoverageDump, Image, ImageClassLoader, LoadedAdapter}
import replay.engine.lanes.EngineThreads
import replay.engine.wire.{FrameReader, FrameWriter}
import replay.protocol.{FromEngine, Protocol, StartFailure, ToEngine}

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
    val threads = new EngineThreads(halt)
    val channel = SocketChannel.open(UnixDomainSocketAddress.of(socket))
    val writer = FrameWriter.start(channel, threads)
    def stop(status: Int): Unit =
      writer.drain(DrainDeadline)
      halt(status)
    try
      val handle: ToEngine => Unit = adapter(imageFolder, handler) match
        case Left(failure) =>
          writer.send(FromEngine.StartFailed(failure))
          untilShutdown(stop)
        case Right(loaded) =>
          val source = HourRuns.from(bucket.exported)
          val engine = Engine.start(loaded, lanes, source, writer.send, CoverageDump.read, threads, stop)
          writer.send(FromEngine.Ready(Protocol.Version, AdapterApi.VERSION))
          engine.handle
      FrameReader.readAll(channel)(handle)
    finally halt(EngineThreads.Failed)

  // After a failed start the JVM stays until it is told to go, so the tool reads the failure and not a lost process.
  private def untilShutdown(stop: Int => Unit): ToEngine => Unit =
    case ToEngine.Shutdown => stop(Engine.Stopped)
    case _ => ()

  /** The adapter of `handler` in the image, or why no hour of the replay can be replayed. */
  def adapter(imageFolder: Path, handler: String): Either[StartFailure, LoadedAdapter] =
    for
      image <- Image.open(imageFolder).toRight(StartFailure.AdapterNotLoaded)
      _ <- Either.cond(image.manifest.adapterApi <= AdapterApi.VERSION, (), StartFailure.AdapterApiUnsupported)
      listed <- image.manifest.handlers.find(_.name == handler).toRight(StartFailure.AdapterNotLoaded)
      loaded <- Adapters
        .load(ImageClassLoader(image.classPath), listed.adapter)
        .left
        .map(_ => StartFailure.AdapterNotLoaded)
    yield loaded
