package replay.build

import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.provider.Provider

/** What a class path holds, by name. Nothing is downloaded to answer it but the POMs. */
fun resolved(classPath: Provider<Configuration>): Provider<ResolvedComponentResult> =
    classPath.flatMap { it.incoming.resolutionResult.rootComponent }

/** Every dependency of a resolved class path, direct or not, from its root. */
internal fun ResolvedComponentResult.allDependencies(): List<ResolvedDependencyResult> {
    val seen = mutableSetOf(this)
    val open = ArrayDeque(seen)
    val found = mutableListOf<ResolvedDependencyResult>()
    while (open.isNotEmpty()) {
        open.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { dependency ->
            found += dependency
            if (seen.add(dependency.selected)) open += dependency.selected
        }
    }
    return found
}
