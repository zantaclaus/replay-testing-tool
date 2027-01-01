package replay.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Two mixes of libraries built for Scala resolve without a word and fail at run time. Two libraries can ask for two
 * versions of a third: Gradle takes the highest, and a method the other one was compiled against can be missing. And
 * one library can be there for Scala 2.13 and for Scala 3: to Gradle these are two libraries, with the same classes.
 *
 * The check holds every version to early-semver, which most of these libraries declare: a minor version of 0.x, and a
 * major version after that, may break what was compiled before it.
 */
@DisableCachingByDefault(because = "It takes no time")
abstract class CompatibleScalaLibraries : DefaultTask() {

    init {
        group = "verification"
        description = "Fails when the Scala libraries on a class path may not fit together"
    }

    /** The root of each resolved class path. */
    @get:Input
    abstract val classPaths: ListProperty<ResolvedComponentResult>

    @TaskAction
    fun check() {
        val found = classPaths.get().map { it.allDependencies() }.flatMap { dependencies ->
            dependencies.mapNotNull(::incompatible) + inTwoScalaBuilds(libraries(dependencies))
        }
        if (found.isNotEmpty()) {
            throw GradleException(
                "These Scala libraries may not fit together:\n" +
                    found.distinct().sorted().joinToString("\n") { "  $it" },
            )
        }
    }

    private fun libraries(dependencies: List<ResolvedDependencyResult>): Set<String> =
        dependencies.map { it.selected.id }.filterIsInstance<ModuleComponentIdentifier>()
            .map { "${it.group}:${it.module}" }.toSet()

    private fun incompatible(dependency: ResolvedDependencyResult): String? {
        val requested = dependency.requested as? ModuleComponentSelector ?: return null
        val selected = dependency.selected.moduleVersion?.version ?: return null
        // A dependency that leaves the version to another one names none.
        if (!builtForScala(requested.module) || requested.version.isEmpty()) return null
        if (EarlySemver.compatible(requested.version, selected)) return null
        return "${requested.group}:${requested.module}:$selected, but ${dependency.from.id.displayName} asks for " +
            requested.version
    }
}
