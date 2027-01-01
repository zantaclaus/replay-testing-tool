package replay.build

import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** How many tests passed, failed and were skipped. [skipped] is null when that cannot be told. */
internal data class TestCounts(val passed: Long, val failed: Long, val skipped: Long?) {

    operator fun plus(other: TestCounts) = TestCounts(
        passed + other.passed,
        failed + other.failed,
        if (skipped == null || other.skipped == null) null else skipped + other.skipped,
    )

    fun writeTo(file: File) {
        file.parentFile.mkdirs()
        file.writeText("$passed $failed ${skipped ?: UNKNOWN}\n")
    }

    companion object {
        /** In the folder of the module's test results. */
        const val FILE = "counts.txt"

        const val UNKNOWN = "-"

        fun readFrom(file: File): TestCounts {
            val (passed, failed, skipped) = file.readText().trim().split(' ')
            return TestCounts(passed.toLong(), failed.toLong(), skipped.toLongOrNull())
        }
    }
}

/**
 * Writes the counts of a test task when its tests end. A munit suite can ignore itself as a whole: Gradle starts and
 * ends it without a test, and it counts as one skipped test. Under a filter munit reports every test that was left out
 * as skipped, and nothing tells those from the tests that are ignored: the skipped tests are not counted then.
 */
internal class CountTests(private val task: Test, private val file: File) : TestListener {

    private val ignoredSuites = AtomicLong()

    override fun afterSuite(suite: TestDescriptor, result: TestResult) {
        if (suite.className != null && result.testCount == 0L) ignoredSuites.incrementAndGet()
        if (suite.parent == null) {
            val skipped = if (filtered()) null else result.skippedTestCount + ignoredSuites.get()
            TestCounts(result.successfulTestCount, result.failedTestCount, skipped).writeTo(file)
        }
    }

    /** The public filter does not hold the patterns of `--tests`. */
    private fun filtered(): Boolean {
        val filter = task.filter as DefaultTestFilter
        return (filter.includePatterns + filter.excludePatterns + filter.commandLineIncludePatterns).isNotEmpty()
    }

    override fun beforeSuite(suite: TestDescriptor) = Unit

    override fun beforeTest(test: TestDescriptor) = Unit

    override fun afterTest(test: TestDescriptor, result: TestResult) = Unit
}
