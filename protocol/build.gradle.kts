plugins {
    id("replay.scala3-module")
}

dependencies {
    api(project(":domain"))
    api(libs.circe.parser)
    testImplementation(project(":domain", "testElements"))
}
