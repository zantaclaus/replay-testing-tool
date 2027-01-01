// Tests that start containers: Testcontainers, and where it finds Docker.

import replay.build.DockerHost
import replay.build.bundle

plugins {
    id("replay.module")
}

dependencies {
    testImplementation(bundle("testcontainers"))
}

tasks.test {
    environment(DockerHost.testEnvironment(providers))
}
