import replay.build.CheckPublishedJars
import replay.build.Scalafmt
import replay.build.runtimeClassPath

plugins {
    `jvm-ecosystem`
    id("replay.test-totals")
    id("replay.scala-format")
}

// The build under kit-consumers/ is not part of this one; its sources are formatted and checked with it.
tasks.withType<Scalafmt>().configureEach {
    sources.from(fileTree("kit-consumers/gradle/src") { include("**/*.scala") })
}

val jacocoAgent = runtimeClassPath("jacocoAgent")

dependencies {
    jacocoAgent(variantOf(libs.jacoco.agent) { classifier("runtime") })
}

val stage = tasks.register<Sync>("stage") {
    group = "build"
    description = "Lays out what the Docker images copy: the tool, the engine class path, the JaCoCo agent, the image-build CLI"
    into(layout.buildDirectory.dir("stage"))
    from(jacocoAgent) { rename { "jacocoagent.jar" } }
    // Two jars of one name would leave one of them out of an image.
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

// Each of these modules is the main class of a JVM in an image, and has a folder of its own with all it runs with.
listOf("tool", "engine", "image-build").forEach { module ->
    val staged = runtimeClassPath("staged-$module")
    dependencies {
        staged(project(":$module"))
    }
    stage {
        // An image must not be built from what the tests would refuse.
        dependsOn(":$module:classPathChecks")
        into(module) { from(staged) }
    }
}

val kitRepo = layout.buildDirectory.dir("kit-repo")

val emptyKitRepo = tasks.register<Delete>("emptyKitRepo") {
    description = "Deletes build/kit-repo, so that it never holds a jar this build no longer publishes"
    delete(kitRepo)
}

val publishKit = tasks.register("publishKit") {
    group = "publishing"
    description = "Publishes the kit and the contract, in Maven layout, to build/kit-repo"
    dependsOn(emptyKitRepo)
    dependsOn(":adapter-api:publishAllPublicationsToKitRepoRepository", ":kit:publishAllPublicationsToKitRepoRepository")
}

tasks.register<CheckPublishedJars>("checkPublishedJars") {
    dependsOn(publishKit)
    published = kitRepo.map { it.dir("io/replay") }
    // The contract is Java, for any Scala. The kit is built for one, and its name says which.
    expected.put("replay-adapter-api", emptySet())
    expected.put(
        "replay-kit_2.13",
        libs.versions.scala213.map { scala ->
            setOf(
                "org.scala-lang:scala-library:$scala compile",
                "io.replay:replay-adapter-api:${project(":adapter-api").version} provided",
            )
        },
    )
}
