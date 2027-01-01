import replay.build.publishedAs

plugins {
    id("replay.published-for-handlers")
}

description = "The contract between a handler and the Replay Tool"
publishedAs("replay-adapter-api")

dependencies {
    // Java alone in the jar; the tests are Scala.
    testImplementation(libs.scala3.library)
    testImplementation(libs.munit)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}
tasks.compileJava {
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}
tasks.javadoc {
    (options as StandardJavadocDocletOptions).apply {
        addStringOption("-release", "17")
        addBooleanOption("Xdoclint:all", true)
        addBooleanOption("Werror", true)
    }
}
