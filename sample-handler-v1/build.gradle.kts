plugins {
    id("replay.sample-handler")
}

dependencies {
    implementation(project(":kit"))
    // The replay JVM supplies the contract, so an image does not carry it.
    compileOnly(project(":adapter-api"))
    testImplementation(project(":adapter-api"))
}
