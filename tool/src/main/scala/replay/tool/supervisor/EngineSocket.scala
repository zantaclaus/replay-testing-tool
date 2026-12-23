package replay.tool.supervisor

import cats.effect.{IO, Resource}
import cats.syntax.all.*

import java.net.{StandardProtocolFamily, UnixDomainSocketAddress}
import java.nio.ByteBuffer
import java.nio.channels.{ServerSocketChannel, SocketChannel}
import java.nio.file.{Files, Path}

/** The connection to the replay JVM, as bytes.
  *
  * @param read
  *   the next bytes; none at the end of the stream
  */
private[supervisor] final case class EngineSocket(read: IO[Option[Array[Byte]]], write: Array[Byte] => IO[Unit])

private[supervisor] object EngineSocket:

  /** @param accept
    *   the connection of the one JVM that was given the path
    */
  final case class Listening(path: Path, accept: IO[EngineSocket])

  private val ReadBytes = 64 * 1024

  /** A socket in a folder only this user can enter. The connection it accepts is closed with it, so whoever starts the
    * JVM after listening has the JVM killed first and the socket closed after.
    */
  val listen: Resource[IO, Listening] =
    for
      folder <- Resource.make(IO.blocking(Files.createTempDirectory("replay-")))(folder =>
        IO.blocking(Files.delete(folder))
      )
      path = folder.resolve("socket")
      server <- Resource.make(IO.blocking(bind(path)))(server => IO.blocking { server.close(); Files.delete(path) })
      accepted <- Resource.make(IO.ref(Option.empty[SocketChannel]))(
        _.get.flatMap(_.traverse_(channel => IO.blocking(channel.close())))
      )
    yield Listening(
      path,
      IO.uncancelable(poll => poll(IO.interruptible(server.accept())).flatTap(channel => accepted.set(Some(channel))))
        .map(over)
    )

  private def bind(path: Path): ServerSocketChannel =
    ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(path))

  /** Interrupting a thread blocked on the channel closes the channel, so cancelling a read or a write never waits. */
  private def over(channel: SocketChannel): EngineSocket =
    EngineSocket(
      read = IO.interruptible:
        val buffer = ByteBuffer.allocate(ReadBytes)
        val count = channel.read(buffer)
        Option.when(count >= 0)(buffer.array.take(count))
      ,
      write = bytes =>
        IO.interruptible:
          val buffer = ByteBuffer.wrap(bytes)
          while buffer.hasRemaining do channel.write(buffer): Unit
    )
