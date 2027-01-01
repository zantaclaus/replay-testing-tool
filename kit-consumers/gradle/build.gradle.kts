// A handler's build that takes the kit as a build outside the tool's repository does: as two published jars.
// It shares nothing with the tool's build but the folder `./gradlew publishKit` fills there.

plugins {
    scala
}

group = "com.example"
version = "1.0.0"

repositories {
    // In a handler repository this is the address of its artifact store.
    maven { url = uri(layout.projectDirectory.dir("../../build/kit-repo")) }
    mavenCentral()
}

dependencies {
    // The kit goes into the image with the handler. The contract does not: the replay JVM supplies it, and the unit
    // tests need it again.
    implementation("io.replay:replay-kit_2.13:1.0.0")
    compileOnly("io.replay:replay-adapter-api:1.0.0")
    testImplementation("io.replay:replay-adapter-api:1.0.0")

    implementation("org.scala-lang:scala-library:2.13.18")
    // The handler's own JSON library; the kit brings none.
    implementation("io.circe:circe-generic_2.13:0.14.17")
    implementation("io.circe:circe-parser_2.13:0.14.17")

    // munit is a JUnit 4 runner, so Gradle runs its suites as they are.
    testImplementation("org.scalameta:munit_2.13:1.3.7")
}

// The kit and the contract are Java 17 class files, so this build needs a JDK 17 or later, and says so.
tasks.withType<ScalaCompile>().configureEach {
    scalaCompileOptions.additionalParameters = listOf("-release", "17")
}

tasks.test {
    useJUnit()
}
