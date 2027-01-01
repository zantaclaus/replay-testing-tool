// Formats the Scala sources of a project with the scalafmt command itself, so .scalafmt.conf decides and nothing else
// does.

import replay.build.Scalafmt

plugins {
    base
}

// The version is in .scalafmt.conf, where editors look for it too.
val settingsFile = rootProject.layout.projectDirectory.file(".scalafmt.conf")
val version = providers.fileContents(settingsFile).asText.map { text ->
    Regex("""(?m)^version\s*=\s*"?([^"\s]+)""").find(text)!!.groupValues[1]
}

val scalafmt = configurations.create("scalafmt") {
    isCanBeConsumed = false
    defaultDependencies {
        add(project.dependencies.create("org.scalameta:scalafmt-cli_2.13:${version.get()}"))
    }
}

tasks.withType<Scalafmt>().configureEach {
    classpath = scalafmt
    settings = settingsFile
    sources.from(fileTree("src") { include("*/scala/**/*.scala") })
}

tasks.register<Scalafmt>("format") {
    description = "Formats the Scala sources"
}
val formatCheck = tasks.register<Scalafmt>("formatCheck") {
    description = "Fails when a Scala source is not formatted"
    args("--test")
    // It leaves no output that could be missing: what it read decides whether it runs again.
    outputs.upToDateWhen { true }
}

tasks.check {
    dependsOn(formatCheck)
}
