plugins {
    id("replay.scala3-module")
}

dependencies {
    api(libs.circe.core)
    testImplementation(project(":adapter-api", "testElements"))
    testImplementation(libs.circe.parser)
}
