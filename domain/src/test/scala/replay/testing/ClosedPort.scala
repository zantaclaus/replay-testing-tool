package replay.testing

import java.net.{ServerSocket, URI}
import scala.util.Using

/** Where nothing listens, for the tests of a server that does not answer. */
object ClosedPort:

  def number(): Int = Using.resource(new ServerSocket(0))(_.getLocalPort)

  def address(): URI = URI.create(s"http://127.0.0.1:${number()}")
