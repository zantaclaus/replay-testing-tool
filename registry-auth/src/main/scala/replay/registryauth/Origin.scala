package replay.registryauth

import java.net.URI

/** The scheme, host and port an address is served from. Credentials, and a token earned with them, go to the registry's
  * origin and to no other: a registry may send a client on to a blob store, which must not learn them.
  */
final case class Origin private (scheme: String, host: String, port: Int)

object Origin:

  /** An address that leaves its port out is at the port of its scheme. */
  def of(address: URI): Origin =
    val scheme = Option(address.getScheme).fold("")(_.toLowerCase)
    val port = if address.getPort >= 0 then address.getPort else if scheme == "https" then 443 else 80
    Origin(scheme, Option(address.getHost).fold("")(_.toLowerCase), port)
