// A handler's code, with the JSON library it chose itself. It stands in for a build in another repository.

import replay.build.library
import replay.build.sources

plugins {
    id("replay.scala213-module")
}

dependencies {
    implementation(library("circe-generic-scala213"))
    implementation(library("circe-parser-scala213"))
}

// The folders the main sources are in, for the builds that show source lines: an image's source roots, and the
// coverage tests of the tool.
configurations.create("sourceRoots") {
    isCanBeResolved = false
    attributes { sources(project) }
    outgoing.artifacts(provider { sourceSets.main.get().scala.srcDirs.filter { it.isDirectory } })
}
