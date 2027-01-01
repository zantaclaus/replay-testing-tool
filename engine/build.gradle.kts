import replay.build.ClassPathProperty
import replay.build.runtimeClassPath

plugins {
    id("replay.scala3-module")
    id("replay.read-only-bucket")
    id("replay.container-tests")
}

// The kit is built with another Scala, so the tests load its adapters as an image's: from a class path named here.
val kitAdapters = runtimeClassPath("kitAdapters")

dependencies {
    implementation(project(":image-adapters"))
    implementation(project(":recording"))
    implementation(libs.slf4j.nop)
    testImplementation(project(":image-adapters", "testElements"))
    testImplementation(project(":recording", "testElements"))
    testImplementation(variantOf(libs.jacoco.agent) { classifier("runtime") })
    testImplementation(libs.bundles.hadoopForParquetWriter)
    testImplementation(libs.bundles.minioContainer)
    kitAdapters(project(":kit", "testElements"))
}

tasks.test {
    jvmArgumentProviders += ClassPathProperty("replay.kitAdapters", files(kitAdapters))
}
