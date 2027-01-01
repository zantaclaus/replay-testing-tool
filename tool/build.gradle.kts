import org.gradle.api.attributes.LibraryElements
import replay.build.ClassPathProperty
import replay.build.NoEngineInTool
import replay.build.resolved
import replay.build.runtimeClassPath
import replay.build.sourceFolders

plugins {
    id("replay.scala3-module")
    id("replay.read-only-bucket")
    id("replay.container-tests")
}

val coverageFixture = runtimeClassPath("coverageFixture", LibraryElements.CLASSES)
val coverageFixtureSources = sourceFolders("coverageFixtureSources")

dependencies {
    implementation(project(":protocol"))
    implementation(project(":recording"))
    implementation(project(":registry-auth"))
    implementation(libs.catsEffect)
    implementation(libs.fs2.io)
    implementation(libs.circe.generic)
    implementation(libs.circe.parser)
    implementation(libs.postgresql)
    implementation(libs.jacoco.core)
    implementation(libs.commonsCompress)
    implementation(libs.mysql)
    implementation(libs.awsS3)
    implementation(libs.bundles.http4s)
    implementation(libs.bundles.doobie)
    implementation(libs.bundles.flyway)
    implementation(libs.bundles.logging)
    testImplementation(project(":recording", "testElements"))
    testImplementation(libs.munit.catsEffect)
    testImplementation(libs.catsEffect.testkit)
    testImplementation(libs.bundles.postgresContainer)
    testImplementation(libs.bundles.mysqlContainer)
    testImplementation(libs.bundles.minioContainer)
    coverageFixture(project(":coverage-fixture"))
    coverageFixtureSources(project(":coverage-fixture", "sourceRoots"))
}

val noEngineInTool = tasks.register<NoEngineInTool>("noEngineInTool") {
    classPaths.add(resolved(configurations.compileClasspath))
    classPaths.add(resolved(configurations.runtimeClasspath))
}
tasks.classPathChecks {
    dependsOn(noEngineInTool)
}

tasks.test {
    // The API samples and their document are checked against the codecs; the web tests read the same samples.
    val contract = rootProject.layout.projectDirectory.dir("contract")
    val apiDocument = rootProject.layout.projectDirectory.file("docs/api.md")
    inputs.dir(contract).withPropertyName("contract").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(apiDocument).withPropertyName("apiDocument").withPathSensitivity(PathSensitivity.NONE)
    systemProperty("replay.contract", contract.asFile.path)
    systemProperty("replay.apiDocument", apiDocument.asFile.path)
    jvmArgumentProviders += ClassPathProperty("replay.coverageFixture", files(coverageFixture))
    jvmArgumentProviders += ClassPathProperty("replay.coverageFixtureSources", files(coverageFixtureSources))

    // FinalizeVolumeSpec takes minutes and gigabytes, so it is ignored unless -Pvolume asks for it. It then runs with the
    // heap it asserts.
    if (providers.gradleProperty("volume").isPresent) {
        maxHeapSize = "512m"
        systemProperty("replay.volume", "true")
    }
}
