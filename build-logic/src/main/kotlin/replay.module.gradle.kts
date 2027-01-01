// What every module shares: its coordinates, the JDK, its jars, its tests, its test classes as a library for other
// modules, the format tasks and the class-path checks.

import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import replay.build.CompatibleScalaLibraries
import replay.build.CountTests
import replay.build.NoHadoopFileSystems
import replay.build.OneTestJvm
import replay.build.TestCounts
import replay.build.resolved

plugins {
    `java-library`
    scala
    id("replay.scala-format")
}

group = "io.replay"
version = "1.0.0"

// The JDK of the images. Everything a module compiles, documents, tests or runs uses it, whatever JDK runs Gradle.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

// The same classes give the same jar, byte for byte: the commit of a sample image is made from the jars.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.withType<ScalaCompile>().configureEach {
    // Gradle passes these two flags on its own. A module names every flag it compiles with, and Scala 3 refuses a flag
    // given twice.
    scalaCompileOptions.isDeprecation = false
    scalaCompileOptions.isUnchecked = false
    scalaCompileOptions.forkOptions.memoryMaximumSize = "1g"
}

val testJar = tasks.register<Jar>("testJar") {
    description = "Packs the test classes and test resources."
    group = LifecycleBasePlugin.BUILD_GROUP
    archiveClassifier = "tests"
    from(sourceSets.test.map { it.output })
}

// The test class path of this module for the tests of another one:
// testImplementation(project(":domain", "testElements")).
val testElements = configurations.create("testElements") {
    isCanBeResolved = false
    extendsFrom(configurations.testImplementation.get(), configurations.testRuntimeOnly.get())
    outgoing.artifact(testJar)
}
dependencies {
    testElements(project)
}

// What the tests and the images must not be made from. A plugin or a module that adds a check hangs it here, and both
// ask for this task alone.
val classPathChecks = tasks.register("classPathChecks") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Runs every check of this module's class paths."
}
val resolvedClassPaths = listOf(
    configurations.compileClasspath,
    configurations.runtimeClasspath,
    configurations.testCompileClasspath,
    configurations.testRuntimeClasspath,
).map(::resolved)
val compatibleScalaLibraries = tasks.register<CompatibleScalaLibraries>("compatibleScalaLibraries") {
    resolvedClassPaths.forEach(classPaths::add)
}
val noHadoopFileSystems = tasks.register<NoHadoopFileSystems>("noHadoopFileSystems") {
    resolvedClassPaths.forEach(classPaths::add)
}
classPathChecks {
    dependsOn(compatibleScalaLibraries, noHadoopFileSystems)
}

// One at a time over all modules: the tests start containers and JVMs of their own, and some measure time.
val oneTestJvm = gradle.sharedServices.registerIfAbsent("oneTestJvm", OneTestJvm::class) {
    maxParallelUsages = 1
}

tasks.test {
    dependsOn(classPathChecks)
    // munit is a JUnit 4 runner.
    useJUnit()
    usesService(oneTestJvm)
    // Gradle would give 512 MB. Nothing here is a test of memory but FinalizeVolumeSpec, which names its own heap.
    maxHeapSize = "4g"
    testLogging {
        events("failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
    val counts = layout.buildDirectory.file("test-results/${TestCounts.FILE}")
    outputs.file(counts).withPropertyName("counts")
    addTestListener(CountTests(this, counts.get().asFile))
    // A JVM that dies before its tests end writes no counts, and those of an earlier run must not stand for it.
    doFirst { counts.get().asFile.delete() }
    // Gradle sees only some of the filters that match nothing: munit reports the tests a filter leaves out as skipped.
    doLast {
        val ran = TestCounts.readFrom(counts.get().asFile)
        if (ran.skipped == null && ran.passed + ran.failed == 0L) {
            throw GradleException("The test filter left no test to run")
        }
    }
}
