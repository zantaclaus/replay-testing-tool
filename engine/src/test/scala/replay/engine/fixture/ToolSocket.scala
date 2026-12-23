package replay.engine.fixture

import replay.protocol.{FrameDecoder, FromEngine, Framing, ToEngine}

import java.net.{StandardProtocolFamily, UnixDomainSocketAddress}
import java.nio.ByteBuffer
import java.nio.channels.{SelectionKey, Selector, ServerSocketChannel, SocketChannel}
import java.nio.file.{Files, Path}
import java.util.concurrent.{LinkedBlockingQueue, TimeUnit}
import scala.annotation.tailrec
import scala.concurrent.duration.FiniteDuration

/** The tool's end of the socket: listens where the replay JVM is told to connect, and speaks the protocol. Every wait
  * has a deadline.
  */
final class ToolSocket private (server: ServerSocketChannel, val path: Path) extends AutoCloseable:

  private val frames = new LinkedBlockingQueue[FromEngine]
  private var connection = Option.empty[SocketChannel]

  /** Waits for the replay JVM to connect, and from then on reads what it sends. */
  def accept(within: FiniteDuration): Unit =
    val selector = Selector.open()
    try
      server.register(selector, SelectionKey.OP_ACCEPT)
      if selector.select(within.toMillis) == 0 then throw new AssertionError(s"no connection within $within")
      val accepted = server.accept()
      accepted.configureBlocking(true)
      connection = Some(accepted)
      val reader = new Thread(() => read(accepted, FrameDecoder[FromEngine]), "tool-socket-reader")
      reader.setDaemon(true)
      reader.start()
    finally selector.close()

  def send(frame: ToEngine): Unit =
    val bytes = ByteBuffer.wrap(Framing.encode(frame).fold(error => throw new AssertionError(error), identity))
    connection.foreach: channel =>
      while bytes.hasRemaining do
        val _ = channel.write(bytes)

  def next(within: FiniteDuration): FromEngine =
    Option(frames.poll(within.toMillis, TimeUnit.MILLISECONDS))
      .getOrElse(throw new AssertionError(s"no frame within $within"))

  /** The frames up to and including the first one `last` accepts. */
  def framesUntil(within: FiniteDuration)(last: PartialFunction[FromEngine, Boolean]): List[FromEngine] =
    val deadline = System.nanoTime() + within.toNanos
    @tailrec def collect(seen: List[FromEngine]): List[FromEngine] =
      val frame = Option(frames.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS))
        .getOrElse(throw new AssertionError(s"no such frame within $within, only ${seen.size} others"))
      if last.applyOrElse(frame, _ => false) then (frame :: seen).reverse else collect(frame :: seen)
    collect(Nil)

  /** Closes the connection, as a tool that died would. */
  def hangUp(): Unit = connection.foreach(_.close())

  def close(): Unit =
    hangUp()
    server.close()
    val _ = Files.deleteIfExists(path)

  @tailrec private def read(channel: SocketChannel, decoder: FrameDecoder[FromEngine]): Unit =
    val buffer = ByteBuffer.allocate(64 * 1024)
    val count =
      try channel.read(buffer)
      catch case _: java.io.IOException => -1
    if count >= 0 then
      val step = decoder.feed(java.util.Arrays.copyOf(buffer.array, count))
      step.frames.foreach(frames.put)
      step.next match
        case Right(next) => read(channel, next)
        case Left(error) => throw new AssertionError(error)

object ToolSocket:

  def listen(): ToolSocket =
    // A socket path may be about 100 bytes at most, so it is kept short.
    val path = Files.createTempDirectory("rt").resolve("s")
    val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
    server.bind(UnixDomainSocketAddress.of(path))
    server.configureBlocking(false)
    new ToolSocket(server, path)
