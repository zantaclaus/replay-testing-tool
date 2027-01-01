package replay.build

import org.gradle.api.GradleException
import org.gradle.api.tasks.scala.ScalaDoc
import org.gradle.kotlin.dsl.newInstance
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import javax.inject.Inject

private val complaint = Regex("""\b(warning|error)s?\b""")

private interface Processes {
    @get:Inject
    val processes: ExecOperations
}

/**
 * Fails the task when scaladoc prints a warning or an error, or writes no page, so that no broken link and no jar
 * without documentation is published. Scaladoc exits with 0 after a warning, also under `-Werror`, so what it prints
 * has to be read. It runs in a process of its own: a listener on a Gradle task hears every task that runs beside it.
 */
fun ScalaDoc.failOnWarnings() {
    val processes = project.objects.newInstance<Processes>().processes
    actions = emptyList()
    doLast {
        destinationDir.deleteRecursively()
        destinationDir.mkdirs()
        val printed = ByteArrayOutputStream()
        val run = processes.javaexec {
            setExecutable(javaLauncher.get().executablePath.asFile)
            mainClass.set("scala.tools.nsc.ScalaDoc")
            classpath = scalaClasspath
            args("-d", destinationDir.path, "-classpath", this@failOnWarnings.classpath.asPath, "-doc-title", title)
            args(scalaDocOptions.additionalParameters.orEmpty())
            args(source.files)
            standardOutput = printed
            errorOutput = printed
            isIgnoreExitValue = true
        }
        if (run.exitValue != 0 || complaint.containsMatchIn(printed.toString())) {
            throw GradleException("scaladoc ended with ${run.exitValue} and printed:\n$printed")
        }
        if (!destinationDir.resolve("index.html").exists()) {
            throw GradleException("scaladoc wrote no index.html")
        }
    }
}
