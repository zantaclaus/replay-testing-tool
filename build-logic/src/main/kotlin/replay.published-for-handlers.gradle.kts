// The two jars a handler's build depends on. `./gradlew publishKit` puts them, in Maven layout, where the build under
// kit-consumers/ looks for them, as a handler repository would find them in its artifact store. A release may be
// published again: the folder is build output. Each module says with `publishedAs` what its jar is called.

plugins {
    id("replay.module")
    `maven-publish`
}

java {
    withSourcesJar()
    withJavadocJar()
}

publishing {
    repositories {
        maven {
            name = "kitRepo"
            url = uri(rootProject.layout.buildDirectory.dir("kit-repo"))
        }
    }
    publications.create<MavenPublication>("jars") {
        from(components["java"])
        pom {
            name = "replay-${project.name}"
            description = provider { project.description }
            organization {
                name = "io.replay"
            }
        }
    }
}

// `publishKit` empties the folder first. The jars of both modules go there, so neither module empties it by itself.
tasks.withType<PublishToMavenRepository>().configureEach {
    mustRunAfter(":emptyKitRepo")
}

// The POM says all there is to say, and every build tool reads it. Gradle's own file next to it would say more to
// Gradle alone: the JDK this build uses, as the least a handler's build needs.
tasks.withType<GenerateModuleMetadata>().configureEach {
    enabled = false
}
