package replay.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads the names and the dependencies a handler's build depends on from the published files themselves. The build
 * under kit-consumers/ would not notice a dependency too many, nor a second jar under another name.
 */
@DisableCachingByDefault(because = "It takes no time")
abstract class CheckPublishedJars : DefaultTask() {

    init {
        group = "verification"
        description = "Fails when the kit or the contract is published under another name or with other dependencies"
    }

    /** The folder of the group the jars are published under. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val published: DirectoryProperty

    /** The dependencies of each published jar, as `group:name:version scope`, by the name of the jar. */
    @get:Input
    abstract val expected: MapProperty<String, Set<String>>

    @TaskAction
    fun check() {
        val files = published.get().asFile.walk().filter(File::isFile).toList()
        val found = files.filter { it.extension == "pom" }.associate { pom ->
            // <name>/<version>/<name>-<version>.pom
            pom.parentFile.parentFile.name to dependenciesOf(pom)
        }
        if (found != expected.get()) {
            throw GradleException("The published jars and their dependencies: expected ${expected.get()}, found $found")
        }
        // Gradle reads a .module file instead of the POM, and it would ask a handler's build for the JDK of this one.
        val modules = files.filter { it.extension == "module" }
        if (modules.isNotEmpty()) {
            throw GradleException("Published beside the POM: ${modules.joinToString(", ") { it.name }}")
        }
    }

    private fun dependenciesOf(pom: File): Set<String> {
        val dependencies = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom)
            .getElementsByTagName("dependency")
        return (0 until dependencies.length).map { dependencies.item(it) as Element }.map { dependency ->
            fun field(name: String) = dependency.getElementsByTagName(name).item(0)?.textContent
            "${field("groupId")}:${field("artifactId")}:${field("version")} ${field("scope")}"
        }.toSet()
    }
}
