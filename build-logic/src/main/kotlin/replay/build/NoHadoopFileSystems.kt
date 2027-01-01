package replay.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** A build check of docs/architecture.md section 3. */
@DisableCachingByDefault(because = "It takes no time")
abstract class NoHadoopFileSystems : DefaultTask() {

    init {
        group = "verification"
        description = "Fails when a Hadoop file system or MapReduce runtime is on a class path"
    }

    /** The root of each resolved class path. */
    @get:Input
    abstract val classPaths: ListProperty<ResolvedComponentResult>

    @TaskAction
    fun check() {
        val found = classPaths.get()
            .flatMap { it.allDependencies() }
            .map { it.selected.id }
            .filterIsInstance<ModuleComponentIdentifier>()
            .filter { library -> forbidden.any(library.module::startsWith) && library.module != neededByParquet }
            .map { it.displayName }
            .distinct()
        if (found.isNotEmpty()) {
            throw GradleException("Forbidden on the class path: ${found.joinToString(", ")}")
        }
    }

    private companion object {
        val forbidden = listOf("hadoop-aws", "hadoop-hdfs", "hadoop-mapreduce")

        // parquet-hadoop cannot build its read options without one class of this library on the class path:
        // ParquetReadOptions.Builder calls ParquetInputFormat, which extends MapReduce's FileInputFormat.
        const val neededByParquet = "hadoop-mapreduce-client-core"
    }
}
