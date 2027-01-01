// A module whose own classes, and those of the modules it runs with, must not write to the bucket.

import replay.build.NoBucketWrites
import replay.build.classFoldersOfModules

plugins {
    id("replay.module")
}

val noBucketWrites = tasks.register<NoBucketWrites>("noBucketWrites") {
    classFolders.from(sourceSets.main.map { it.output.classesDirs }, classFoldersOfModules(configurations.runtimeClasspath))
}
tasks.named("classPathChecks") {
    dependsOn(noBucketWrites)
}
