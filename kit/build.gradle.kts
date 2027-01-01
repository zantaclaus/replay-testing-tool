import replay.build.failOnWarnings
import replay.build.publishedAs

plugins {
    id("replay.scala213-module")
    id("replay.published-for-handlers")
}

description = "Writes the replay adapter of a Scala handler: derived fakes and a deterministic run loop"
publishedAs("replay-kit_2.13")

dependencies {
    // The replay JVM supplies the contract, so neither an image nor a handler's build gets it from the kit.
    compileOnly(project(":adapter-api"))
    testImplementation(project(":adapter-api"))
}

tasks.scaladoc {
    scalaDocOptions.additionalParameters = tasks.compileScala.get().scalaCompileOptions.additionalParameters
    failOnWarnings()
}
tasks.named<Jar>("javadocJar") {
    from(tasks.scaladoc)
}

// A `compileOnly` dependency is not in a POM by itself. The kit's POM names the contract as `provided`, so that a
// handler's build sees which contract the kit was compiled against.
publishing.publications.named<MavenPublication>("jars") {
    val contract = mapOf(
        "groupId" to project.group,
        "artifactId" to "replay-adapter-api",
        "version" to project.version,
        "scope" to "provided",
    )
    pom.withXml {
        val dependencies = asNode().children().filterIsInstance<groovy.util.Node>()
            .single { (it.name() as groovy.namespace.QName).localPart == "dependencies" }
        val dependency = dependencies.appendNode("dependency")
        contract.forEach { (name, value) -> dependency.appendNode(name, value) }
    }
}
