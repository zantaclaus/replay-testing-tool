package replay.build

import org.gradle.api.NamedDomainObjectProvider
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.attributes.AttributeContainer
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.kotlin.dsl.named
import org.gradle.process.CommandLineArgumentProvider

/**
 * A class path of its own, beside those of the module: what another JVM or another class loader runs. It takes the
 * runtime jars of the modules and libraries declared for it, whatever Scala they are built with.
 */
fun Project.runtimeClassPath(name: String, elements: String = LibraryElements.JAR): NamedDomainObjectProvider<Configuration> =
    configurations.register(name) {
        isCanBeConsumed = false
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(elements))
        }
    }

/** The folders of the main sources of the modules declared for it: what the `sourceRoots` of a module offers. */
fun Project.sourceFolders(name: String): NamedDomainObjectProvider<Configuration> =
    configurations.register(name) {
        isCanBeConsumed = false
        attributes { sources(this@sourceFolders) }
    }

/** What tells source folders from jars and classes. */
internal fun AttributeContainer.sources(project: Project) {
    attribute(Category.CATEGORY_ATTRIBUTE, project.objects.named(Category.DOCUMENTATION))
    attribute(DocsType.DOCS_TYPE_ATTRIBUTE, project.objects.named(DocsType.SOURCES))
}

/** A class path as a system property, for a JVM that loads it in a class loader of its own. */
class ClassPathProperty(
    @get:Input val property: String,
    @get:Classpath val classPath: FileCollection,
) : CommandLineArgumentProvider {
    // A module without Java sources still names the folder of its Java classes, which is never made.
    override fun asArguments(): Iterable<String> = listOf("-D$property=${classPath.filter { it.exists() }.asPath}")
}

/** The compiled classes of the other modules on a class path, as folders. */
internal fun Project.classFoldersOfModules(classPath: Provider<Configuration>): Provider<FileCollection> = classPath.map {
    it.incoming.artifactView {
        componentFilter { id -> id is ProjectComponentIdentifier }
        attributes {
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.CLASSES))
        }
    }.files
}
