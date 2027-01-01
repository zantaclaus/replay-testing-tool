package replay.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Hard rule 7 of AGENTS.md: the service and the replay JVM share only what both may know, and talk in `protocol` frames.
 */
@DisableCachingByDefault(because = "It takes no time")
abstract class NoEngineInTool : DefaultTask() {

    init {
        group = "verification"
        description = "Fails when the tool depends on the engine or the handler contract, directly or through a module"
    }

    /** The root of each resolved class path. */
    @get:Input
    abstract val classPaths: ListProperty<ResolvedComponentResult>

    @TaskAction
    fun check() {
        val found = classPaths.get()
            .flatMap { it.allDependencies() }
            .filter { (it.selected.id as? ProjectComponentIdentifier)?.projectPath in forbidden }
            .map { "${it.from.id.displayName} depends on ${it.selected.id.displayName}" }
            .distinct()
        if (found.isNotEmpty()) {
            throw GradleException(
                "Hard rule 7 of AGENTS.md: `tool` never depends on `engine` or `adapter-api`, but " +
                    found.joinToString(", "),
            )
        }
    }

    private companion object {
        val forbidden = setOf(":engine", ":adapter-api")
    }
}
