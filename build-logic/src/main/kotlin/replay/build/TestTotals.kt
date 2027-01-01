package replay.build

import org.gradle.api.file.RegularFile
import org.gradle.api.provider.MapProperty
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.tooling.events.FinishEvent
import org.gradle.tooling.events.OperationCompletionListener
import org.gradle.tooling.events.task.TaskFailureResult
import org.gradle.tooling.events.task.TaskFinishEvent
import org.gradle.tooling.events.task.TaskSkippedResult
import java.util.Optional
import java.util.concurrent.ConcurrentSkipListMap
import kotlin.jvm.optionals.getOrNull

/**
 * Prints the counts of the test tasks of a build. A test task that is up to date counts with its last run; one that did
 * not get its turn, or has no tests, is left out. One that failed although no test did, for example because its JVM
 * died, is named without numbers. When the JVM dies after a test failed, the counts are those up to that moment.
 */
abstract class TestTotals : BuildService<TestTotals.Parameters>, OperationCompletionListener, AutoCloseable {

    interface Parameters : BuildServiceParameters {
        /** Where each test task writes its counts, by the path of the task. */
        val counts: MapProperty<String, RegularFile>
    }

    private val modules = ConcurrentSkipListMap<String, Optional<TestCounts>>()

    override fun onFinish(event: FinishEvent) {
        if (event !is TaskFinishEvent || event.result is TaskSkippedResult) return
        val task = event.descriptor.taskPath
        val file = parameters.counts.get()[task]?.asFile ?: return
        val counts = Optional.of(file).filter { it.exists() }.map(TestCounts::readFrom)
        modules[task.removePrefix(":").removeSuffix(":test")] =
            if (event.result is TaskFailureResult) counts.filter { it.failed > 0 } else counts
    }

    override fun close() {
        if (modules.isEmpty()) return
        println("\nTests%24s %7s %7s %7s".format("", "passed", "failed", "skipped"))
        modules.forEach { (name, counts) -> printLine(name, counts.getOrNull()) }
        val counted = modules.values.mapNotNull { it.getOrNull() }
        if (counted.isEmpty()) return
        val total = if (counted.size == modules.size) "total" else "total of the others"
        printLine(total, counted.reduce(TestCounts::plus))
    }

    private fun printLine(name: String, counts: TestCounts?) = println(
        if (counts == null) {
            "  %-27s not counted: the task failed, and not by a test".format(name)
        } else {
            "  %-27s %7d %7d %7s".format(name, counts.passed, counts.failed, counts.skipped ?: TestCounts.UNKNOWN)
        },
    )
}
