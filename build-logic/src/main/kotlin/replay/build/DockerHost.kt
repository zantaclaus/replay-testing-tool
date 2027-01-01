package replay.build

import org.gradle.api.provider.ProviderFactory
import java.io.File

object DockerHost {

    private val standardSocket = File("/var/run/docker.sock")

    /**
     * Testcontainers looks for Docker at the standard socket. Colima serves it from the user's home instead, so the
     * tests are pointed there, but only when nothing else already says where Docker is.
     */
    fun testEnvironment(providers: ProviderFactory): Map<String, String> {
        val colimaSocket = File(System.getProperty("user.home"), ".colima/default/docker.sock")
        val onlyColima = !providers.environmentVariable("DOCKER_HOST").isPresent &&
            !standardSocket.exists() && colimaSocket.exists()
        return if (onlyColima) {
            mapOf(
                "DOCKER_HOST" to "unix://$colimaSocket",
                "TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE" to standardSocket.path,
            )
        } else {
            emptyMap()
        }
    }
}
