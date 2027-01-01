// The code of v2 with other rules: it compiles v2's sources, all but the rules file, next to a rules file of its own.

plugins {
    id("replay.sample-handler")
}

dependencies {
    implementation(project(":kit"))
    // The replay JVM supplies the contract, so an image does not carry it.
    compileOnly(project(":adapter-api"))
    testImplementation(project(":adapter-api"))
}

sourceSets.main {
    val v2 = rootProject.file("sample-handler-v2/src/main")
    val rulesOfV2 = v2.resolve("scala/com/example/allocation/AllocateOrderRules.scala")
    scala {
        srcDir(v2.resolve("scala"))
        exclude { it.file == rulesOfV2 }
    }
    resources.srcDir(v2.resolve("resources"))
}
