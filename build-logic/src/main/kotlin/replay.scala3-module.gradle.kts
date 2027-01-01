// A module in the Scala of the tool: Scala 3, with warnings as errors.

import replay.build.library

plugins {
    id("replay.module")
}

base.archivesName = "${project.name}_3"

dependencies {
    api(library("scala3-library"))
    testImplementation(library("munit"))
}

tasks.withType<ScalaCompile>().configureEach {
    scalaCompileOptions.additionalParameters = listOf(
        "-Wunused:all",
        "-Wvalue-discard",
        "-deprecation",
        "-feature",
        "-Werror",
        // The compiler's own default, written out. Without it Gradle adds `-release` with the number of the JDK, and the
        // class files would change with the JDK.
        "-Xunchecked-java-output-version:8",
        // The compiler writes the path of each source next to its class files: from the repository root, not the path on
        // this machine.
        "-sourceroot",
        rootDir.path,
    )
}
