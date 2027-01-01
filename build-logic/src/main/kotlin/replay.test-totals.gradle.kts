// Prints how many tests passed, failed and were skipped, per module and in all, at the end of a build that ran tests.

import org.gradle.build.event.BuildEventsListenerRegistry
import replay.build.TestCounts
import replay.build.TestTotals

interface Events {
    @get:Inject
    val registry: BuildEventsListenerRegistry
}

val totals = gradle.sharedServices.registerIfAbsent("testTotals", TestTotals::class) {
    subprojects.forEach { module ->
        val counts = module.layout.buildDirectory.file("test-results/${TestCounts.FILE}")
        parameters.counts.put("${module.path}:test", counts)
    }
}
objects.newInstance<Events>().registry.onTaskCompletion(totals)
