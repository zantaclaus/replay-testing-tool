package replay.tool.database

import cats.effect.{IO, Ref, Resource}
import com.comcast.ip4s.*
import fs2.Stream
import fs2.io.net.{Network, Socket}
import replay.tool.settings.DatabaseSettings

import java.net.URI

/** Stands between a client and Postgres. Once silenced it drops what either side sends and closes nothing, as a host
  * that vanished from the network does.
  *
  * @param url
  *   the database's address through the proxy
  */
final class SilencedProxy private (val url: String, silenced: Ref[IO, Boolean]):

  def silence: IO[Unit] = silenced.set(true)

object SilencedProxy:

  def to(database: DatabaseSettings): Resource[IO, SilencedProxy] =
    val server = URI.create(database.url.stripPrefix("jdbc:"))
    for
      silenced <- Resource.eval(IO.ref(false))
      host <- Resource.eval(IO.fromOption(Host.fromString(server.getHost))(IllegalArgumentException("host")))
      port <- Resource.eval(IO.fromOption(Port.fromInt(server.getPort))(IllegalArgumentException("port")))
      listening <- Network[IO].bind(SocketAddress(ip"127.0.0.1", Port.Wildcard))
      forwarding = listening.accept.map: client =>
        Stream
          .resource(Network[IO].connect(SocketAddress(host, port)))
          .flatMap(postgres =>
            heard(client, silenced).through(postgres.writes).merge(answered(postgres, client, silenced))
          )
      _ <- forwarding.parJoinUnbounded.compile.drain.background
    yield SilencedProxy(s"jdbc:postgresql://127.0.0.1:${listening.address.asIpUnsafe.port}${server.getPath}", silenced)

  private def answered(postgres: Socket[IO], client: Socket[IO], silenced: Ref[IO, Boolean]): Stream[IO, Nothing] =
    heard(postgres, silenced).through(client.writes)

  private def heard(from: Socket[IO], silenced: Ref[IO, Boolean]): Stream[IO, Byte] =
    from.reads.chunks.evalFilterNot(_ => silenced.get).unchunks
