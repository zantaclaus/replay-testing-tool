// The kit and the sample handlers are compiled with the Scala of the handlers the kit serves, not with the Scala of
// the tool.

import replay.build.library

plugins {
    id("replay.module")
}

base.archivesName = "${project.name}_2.13"

dependencies {
    api(library("scala213-library"))
    testImplementation(library("munit-scala213"))
}

tasks.withType<ScalaCompile>().configureEach {
    scalaCompileOptions.additionalParameters =
        listOf("-Wunused", "-Wvalue-discard", "-deprecation", "-feature", "-Werror", "-release", "17")
}
