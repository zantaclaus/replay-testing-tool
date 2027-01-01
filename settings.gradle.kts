pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "replay-tool"

include(
    "adapter-api",
    "domain",
    "protocol",
    "recording",
    "registry-auth",
    "image-adapters",
    "engine",
    "image-build",
    "tool",
    "coverage-fixture",
    "kit",
    "sample-handler-v1",
    "sample-handler-v2",
    "sample-handler-v2-approved",
    "mock-data",
)

// What the coverage tests of the tool measure, next to those tests.
project(":coverage-fixture").projectDir = file("tool/src/test/coverage-fixture")
