package replay.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * A build check of docs/architecture.md section 3. It looks at the classes we compiled, not at the AWS SDK, which holds
 * every S3 operation. A class file names the methods and types it uses as plain text in its constant pool.
 */
@DisableCachingByDefault(because = "It takes no time")
abstract class NoBucketWrites : DefaultTask() {

    init {
        group = "verification"
        description = "Fails when a class of ours on the class path can write to or delete from S3"
    }

    @get:Classpath
    abstract val classFolders: ConfigurableFileCollection

    @TaskAction
    fun check() {
        val writers = classFolders.asFileTree.matching { include("**/*.class") }.filter { classFile ->
            val text = classFile.readBytes().toString(Charsets.ISO_8859_1)
            bucketWrites.any(text::contains)
        }
        if (!writers.isEmpty) {
            val names = writers.joinToString(", ") { it.name }
            throw GradleException("The bucket is read-only, but these classes can write to it: $names")
        }
    }

    private companion object {
        val bucketWrites = listOf("PutObject", "DeleteObject", "MultipartUpload")
    }
}
