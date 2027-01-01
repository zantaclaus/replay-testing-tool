package replay.build

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

/** What a CI job of a sample handler would pass to the image-build command. */
interface SampleImage {
    @get:Input
    val pullRequest: Property<Int>

    /** The handler's jar and the jars it runs with. */
    @get:Classpath
    val handlerJars: ConfigurableFileCollection

    @get:Classpath
    val testJar: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val sourceRoots: ConfigurableFileCollection
}

/** Runs the image-build command once for each sample image. */
@DisableCachingByDefault(because = "Its result is in a registry")
abstract class PushSampleImages : DefaultTask() {

    @get:Input
    abstract val registry: Property<String>

    @get:Input
    abstract val repository: Property<String>

    @get:Classpath
    abstract val command: ConfigurableFileCollection

    /** The contract jar. It ends the class path of each image. */
    @get:Classpath
    abstract val contract: ConfigurableFileCollection

    @get:Nested
    abstract val launcher: Property<JavaLauncher>

    @get:Nested
    abstract val images: ListProperty<SampleImage>

    /** Source roots are named relative to the working directory of the command, so it runs from here. */
    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:Inject
    abstract val processes: ExecOperations

    @TaskAction
    fun push() = images.get().forEach { image ->
        processes.javaexec {
            setExecutable(launcher.get().executablePath.asFile)
            mainClass.set("replay.imagebuild.Main")
            classpath = command
            workingDir = repositoryRoot.get().asFile
            args("--registry", registry.get(), "--repository", repository.get())
            args(arguments(image))
        }
    }

    private fun arguments(image: SampleImage): List<String> {
        val handlerJars = image.handlerJars.files
        val testJar = image.testJar.singleFile
        // The three variants live at one git commit, so each gets a commit of its own: the SHA-1 of its jars.
        val commit = sha1((handlerJars + testJar).map { sha1(it.readBytes()) }.reduce(ByteArray::plus))
        val root = repositoryRoot.get().asFile
        return listOf(
            "--commit", commit.joinToString("") { "%02x".format(it) },
            "--pull-request", image.pullRequest.get().toString(),
            "--test-jar", testJar.path,
        ) + image.sourceRoots.flatMap { listOf("--source-root", it.relativeTo(root).path) } +
            listOf("--class-path", (handlerJars + contract.singleFile).joinToString(File.pathSeparator))
    }

    private fun sha1(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(bytes)
}
