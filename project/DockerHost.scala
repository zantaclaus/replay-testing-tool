import sbt.*

object DockerHost {

  private val standardSocket = file("/var/run/docker.sock")

  /** Testcontainers looks for Docker at the standard socket. Colima serves it from the user's home instead, so forked
    * tests are pointed there, but only when nothing else already says where Docker is.
    */
  def testEnvironment: Map[String, String] = {
    val colimaSocket = file(sys.props("user.home")) / ".colima" / "default" / "docker.sock"
    val onlyColima = !sys.env.contains("DOCKER_HOST") && !standardSocket.exists && colimaSocket.exists
    if (onlyColima)
      Map(
        "DOCKER_HOST" -> s"unix://$colimaSocket",
        "TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE" -> standardSocket.getPath
      )
    else Map.empty
  }
}
