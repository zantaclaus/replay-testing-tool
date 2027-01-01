package replay.build

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SkipWhenEmpty
import org.gradle.work.DisableCachingByDefault

/** Runs the scalafmt command over [sources]. Without a file named, scalafmt would take every file of the repository. */
@DisableCachingByDefault(because = "It leaves no output")
abstract class Scalafmt : JavaExec() {

    @get:InputFiles
    @get:SkipWhenEmpty
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val settings: RegularFileProperty

    init {
        group = "formatting"
        mainClass.set("org.scalafmt.cli.Cli")
    }

    override fun exec() {
        args("--no-progress-bar", "--config", settings.get().asFile.path)
        args(sources.files)
        super.exec()
    }
}
