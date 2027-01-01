// What the replay JVM and the image-build command both do with a handler's image: load its adapters and describe them.
// Apart from the engine, so that the command does not carry what the engine reads Parquet and S3 with.

plugins {
    id("replay.scala3-module")
}

dependencies {
    api(project(":adapter-api"))
    api(project(":protocol"))
    testImplementation(project(":protocol", "testElements"))
}
