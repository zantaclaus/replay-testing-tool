import replay.build.PushSampleImages
import replay.build.SampleImage
import replay.build.runtimeClassPath
import replay.build.sourceFolders

plugins {
    id("replay.scala3-module")
    id("replay.container-tests")
}

val contractJar = runtimeClassPath("contractJar")

dependencies {
    implementation(project(":image-adapters"))
    implementation(project(":registry-auth"))
    implementation(libs.commonsCompress)
    testImplementation(project(":image-adapters", "testElements"))
    contractJar(project(":adapter-api"))
}

val pushSampleImages = tasks.register<PushSampleImages>("pushSampleImages") {
    group = "playground"
    description = "Pushes the three sample handler images: -Pregistry=<registry url> -Prepository=<repository>"
    registry = providers.gradleProperty("registry")
    repository = providers.gradleProperty("repository")
    command.from(sourceSets.main.map { it.runtimeClasspath })
    contract.from(contractJar)
    launcher = javaToolchains.launcherFor(java.toolchain)
    repositoryRoot = rootProject.layout.projectDirectory
}

// In the order of their pull requests: PR-1, PR-2, PR-3.
listOf("sample-handler-v1", "sample-handler-v2", "sample-handler-v2-approved").forEachIndexed { index, handler ->
    val classPath = runtimeClassPath("$handler-classPath")
    val tests = runtimeClassPath("$handler-testJar")
    val sources = sourceFolders("$handler-sourceRoots")
    dependencies {
        classPath(project(":$handler"))
        tests(project(":$handler", "testElements")) { isTransitive = false }
        sources(project(":$handler", "sourceRoots"))
    }
    pushSampleImages {
        images.add(
            objects.newInstance<SampleImage>().apply {
                pullRequest = index + 1
                handlerJars.from(classPath)
                testJar.from(tests)
                sourceRoots.from(sources)
            },
        )
    }
}
