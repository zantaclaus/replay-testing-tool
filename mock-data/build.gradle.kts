import replay.build.ClassPathProperty
import replay.build.runtimeClassPath

plugins {
    id("replay.scala3-module")
    id("replay.container-tests")
}

// The sample handlers are built with another Scala than the generator, so it has none of them on its class path: it
// loads v1 from the class path named here and runs it through its adapters.
val sampleHandlerV1 = runtimeClassPath("sampleHandlerV1")
// One test holds the oracle's triggers against v2 itself.
val sampleHandlerV2 = runtimeClassPath("sampleHandlerV2")

dependencies {
    implementation(project(":recording"))
    implementation(project(":adapter-api"))
    implementation(libs.circe.parser)
    implementation(libs.mysql)
    implementation(libs.bundles.hadoopForParquetWriter)
    testImplementation(project(":recording", "testElements"))
    testImplementation(libs.bundles.mysqlContainer)
    testImplementation(libs.bundles.minioContainer)
    sampleHandlerV1(project(":sample-handler-v1"))
    sampleHandlerV2(project(":sample-handler-v2"))
}

tasks.test {
    jvmArgumentProviders += ClassPathProperty("replay.sampleHandlerV1", files(sampleHandlerV1))
    jvmArgumentProviders += ClassPathProperty("replay.sampleHandlerV2", files(sampleHandlerV2))
}

tasks.register<JavaExec>("run") {
    group = "playground"
    description = "Loads mock recorded runs. Without --args=\"...\" it says what is missing and lists every option."
    classpath(sourceSets.main.map { it.runtimeClasspath })
    mainClass = "replay.mockdata.loadMockData"
    // Small enough to show that the memory of the loader does not grow with an hour.
    maxHeapSize = "768m"
    jvmArgumentProviders += ClassPathProperty("replay.sampleHandlerV1", files(sampleHandlerV1))
    // A relative --planted path lands where the caller expects.
    workingDir = rootProject.projectDir
}
