import ClassPathChecks.*
import Dependencies.*

ThisBuild / scalaVersion := scala3
ThisBuild / organization := "io.replay"
ThisBuild / version := "1.0.0"

lazy val scalaModule = hadoopCheck ++ Seq(
  scalacOptions ++= Seq("-Wunused:all", "-Wvalue-discard", "-deprecation", "-feature", "-Werror"),
  libraryDependencies += munit % Test,
  Test / fork := true,
  Test / envVars ++= DockerHost.testEnvironment,
  publish / skip := true
)

// The two jars a handler's build depends on. `sbt publishKit` puts them, in Maven layout, where the builds under
// kit-consumers/ look for them, as a handler repository would find them in its artifact store. A release may be
// published again: the folder is build output.
lazy val publishedForHandlers = Seq(
  publishTo := Some(Resolver.file("kit-repo", (ThisBuild / baseDirectory).value / "target" / "kit-repo")),
  publishConfiguration := publishConfiguration.value.withOverwrite(true)
)
addCommandAlias("publishKit", "adapter-api/publish; kit/publish")

lazy val `adapter-api` = project
  .settings(
    publishedForHandlers,
    name := "replay-adapter-api",
    description := "The contract between a handler and the Replay Tool",
    crossPaths := false,
    autoScalaLibrary := false,
    javacOptions ++= Seq("--release", "17"),
    Compile / compile / javacOptions ++= Seq("-Xlint:all", "-Werror"),
    Compile / doc / javacOptions ++= Seq("-Xdoclint:all", "-Werror"),
    libraryDependencies ++= Seq(scala3Library % Test, munit % Test)
  )

lazy val domain = project
  .dependsOn(`adapter-api` % "test->test")
  .settings(scalaModule, libraryDependencies ++= Seq(circeCore, circeParser % Test))

lazy val protocol = project
  .dependsOn(domain % "compile->compile;test->test")
  .settings(scalaModule, libraryDependencies += circeParser)

lazy val recording = project
  .dependsOn(domain % "compile->compile;test->test")
  .settings(
    scalaModule,
    libraryDependencies ++= Seq(parquet, awsS3) ++ hadoopForParquet ++
      (hadoopForParquetWriter ++ testcontainers ++ minioContainer).map(_ % Test)
  )

lazy val `registry-auth` = project.settings(scalaModule, libraryDependencies += circeParser)

// What the replay JVM and the image-build command both do with a handler's image: load its adapters and describe them.
// Apart from the engine, so that the command does not carry what the engine reads Parquet and S3 with.
lazy val `image-adapters` = project
  .dependsOn(`adapter-api`, protocol % "compile->compile;test->test")
  .settings(scalaModule)

lazy val engine = project
  .dependsOn(`image-adapters` % "compile->compile;test->test", recording % "compile->compile;test->test")
  .settings(
    scalaModule,
    readOnlyBucketCheck,
    libraryDependencies ++= slf4jNop +:
      (jacocoAgent +: (hadoopForParquetWriter ++ testcontainers ++ minioContainer)).map(_ % Test),
    // The kit is built with another Scala, so the tests load its adapters as an image's: from a class path named here.
    Test / javaOptions += classPathProperty("replay.kitAdapters", kit / Test / fullClasspath).value
  )

lazy val pushSampleImages =
  inputKey[Unit]("Pushes the three sample handler images: pushSampleImages <registry url> <repository>")

lazy val `image-build` = project
  .dependsOn(`image-adapters` % "compile->compile;test->test", `registry-auth`)
  .settings(
    scalaModule,
    libraryDependencies ++= commonsCompress +: testcontainers.map(_ % Test),
    // The command runs from the repository root, because source roots are named relative to the working directory.
    run / fork := true,
    run / baseDirectory := (ThisBuild / baseDirectory).value,
    pushSampleImages := {
      val Seq(registry, repository) = complete.DefaultParsers.spaceDelimited("<registry url> <repository>").parsed
      val images = Seq(
        sampleImage(`sample-handler-v1`, pullRequest = 1).value,
        sampleImage(`sample-handler-v2`, pullRequest = 2).value,
        sampleImage(`sample-handler-v2-approved`, pullRequest = 3).value
      )
      val command = (Compile / run / runner).value
      val classPath = (Runtime / fullClasspath).value.map(_.data)
      val log = streams.value.log
      images.foreach { image =>
        val arguments = Seq("--registry", registry, "--repository", repository) ++ image
        command.run("replay.imagebuild.Main", classPath, arguments, log).get
      }
    }
  )

/** The image-build arguments a CI job of the sample handler would pass. */
def sampleImage(handler: Project, pullRequest: Int) = Def.task {
  val root = (ThisBuild / baseDirectory).value.toPath
  val handlerJars = (handler / Runtime / fullClasspathAsJars).value.map(_.data)
  val testJar = (handler / Test / packageBin).value
  val contractJar = (`adapter-api` / Compile / packageBin).value
  val sourceRoots = (handler / Compile / unmanagedSourceDirectories).value.filter(_.isDirectory)
  // The three variants live at one git commit, so each gets a commit of its own: the SHA-1 of its jars.
  val commit = Hash.toHex(Hash((handlerJars :+ testJar).flatMap(jar => Hash(jar)).toArray))
  val sources = sourceRoots.flatMap(folder => Seq("--source-root", root.relativize(folder.toPath).toString))
  Seq("--commit", commit, "--pull-request", pullRequest.toString, "--test-jar", testJar.toString) ++ sources ++
    Seq("--class-path", (handlerJars :+ contractJar).mkString(java.io.File.pathSeparator))
}

lazy val tool = project
  .dependsOn(protocol, recording % "compile->compile;test->test", `registry-auth`)
  .settings(
    scalaModule,
    readOnlyBucketCheck,
    libraryDependencies ++= Seq(
      catsEffect,
      fs2Io,
      circeGeneric,
      circeParser,
      postgresql,
      jacocoCore,
      commonsCompress,
      mysql,
      awsS3
    ) ++
      http4s ++ doobie ++ flyway ++ logging ++
      (Seq(munitCatsEffect, catsEffectTestkit) ++ testcontainers ++ postgresContainer ++ mysqlContainer ++
        minioContainer).map(_ % Test),
    // The API samples and their document are checked against the codecs; the web tests read the same samples.
    Test / javaOptions ++= Seq(
      s"-Dreplay.contract=${(ThisBuild / baseDirectory).value / "contract"}",
      s"-Dreplay.apiDocument=${(ThisBuild / baseDirectory).value / "docs" / "api.md"}",
      classPathProperty("replay.coverageFixture", `coverage-fixture` / Runtime / fullClasspath).value,
      s"-Dreplay.coverageFixtureSources=${(`coverage-fixture` / Compile / scalaSource).value}"
    )
  )

// The kit and the sample handlers are compiled with the Scala of the handlers the kit serves, not with the Scala of
// the tool.
lazy val scala2Module = Seq(
  scalaVersion := scala213,
  scalacOptions ++= Seq("-Wunused", "-Wvalue-discard", "-deprecation", "-feature", "-Werror", "-release", "17"),
  libraryDependencies += munit % Test,
  Test / fork := true
)

lazy val kit = project
  .dependsOn(`adapter-api` % Provided)
  .settings(
    scala2Module,
    publishedForHandlers,
    name := "replay-kit",
    description := "Writes the replay adapter of a Scala handler: derived fakes and a deterministic run loop"
  )

lazy val sampleHandler = scala2Module ++ Seq(
  publish / skip := true,
  libraryDependencies ++= Seq(circeGeneric, circeParser)
)

// What the coverage tests of the tool measure: a handler's code is Scala 2.13, and Scala 3 writes other class files.
lazy val `coverage-fixture` = project.in(file("tool/src/test/coverage-fixture")).settings(sampleHandler)

lazy val `sample-handler-v1` = project.dependsOn(kit, `adapter-api` % Provided).settings(sampleHandler)
lazy val `sample-handler-v2` = project.dependsOn(kit, `adapter-api` % Provided).settings(sampleHandler)

// The code of v2 with other rules: it compiles v2's sources, all but the rules file, next to a rules file of its own.
lazy val `sample-handler-v2-approved` = project
  .dependsOn(kit, `adapter-api` % Provided)
  .settings(
    sampleHandler,
    Compile / unmanagedSourceDirectories += (`sample-handler-v2` / Compile / scalaSource).value,
    Compile / unmanagedResourceDirectories += (`sample-handler-v2` / Compile / resourceDirectory).value,
    Compile / unmanagedSources / excludeFilter := {
      val rulesOfV2 = (`sample-handler-v2` / Compile / scalaSource).value.toPath.resolve(
        "com/example/allocation/AllocateOrderRules.scala"
      )
      HiddenFileFilter || new SimpleFileFilter(_.toPath == rulesOfV2)
    }
  )

/** A class path as a system property, for a JVM that loads it in a class loader of its own. */
def classPathProperty(property: String, classPath: TaskKey[Classpath]) = Def.task {
  s"-D$property=${classPath.value.map(_.data).mkString(java.io.File.pathSeparator)}"
}

// The sample handlers are built with another Scala than the generator, so it has none of them on its class path: it
// loads v1 from the class path named here and runs it through its adapters.
lazy val `mock-data` = project
  .dependsOn(recording % "compile->compile;test->test", `adapter-api`)
  .settings(
    scalaModule,
    libraryDependencies ++= (circeParser +: mysql +: hadoopForParquetWriter) ++
      (testcontainers ++ mysqlContainer ++ minioContainer).map(_ % Test),
    // The loader runs in a JVM of its own, small enough to show that its memory does not grow with an hour, and
    // from the repository root, so a relative --planted path lands where the caller expects.
    run / fork := true,
    run / javaOptions ++= Seq(
      "-Xmx768m",
      classPathProperty("replay.sampleHandlerV1", `sample-handler-v1` / Runtime / fullClasspath).value
    ),
    run / baseDirectory := (ThisBuild / baseDirectory).value,
    // One test holds the oracle's triggers against v2 itself.
    Test / javaOptions ++= Seq(
      classPathProperty("replay.sampleHandlerV1", `sample-handler-v1` / Runtime / fullClasspath).value,
      classPathProperty("replay.sampleHandlerV2", `sample-handler-v2` / Runtime / fullClasspath).value
    )
  )

lazy val JacocoAgent = config("jacocoAgent").hide
lazy val stage =
  taskKey[File](
    "Lays out what the Docker images copy: the tool, the engine class path, the JaCoCo agent, the image-build CLI"
  )

lazy val root = project
  .in(file("."))
  .aggregate(
    `adapter-api`,
    domain,
    protocol,
    recording,
    `registry-auth`,
    `image-adapters`,
    engine,
    `image-build`,
    tool,
    `coverage-fixture`,
    kit,
    `sample-handler-v1`,
    `sample-handler-v2`,
    `sample-handler-v2-approved`,
    `mock-data`
  )
  .settings(
    name := "replay-tool",
    publish / skip := true,
    // The builds under kit-consumers/ are not part of this one; their sources are formatted and checked with it.
    Compile / scalafmt / unmanagedSources ++= (baseDirectory.value / "kit-consumers" * "*" / "src" ** "*.scala").get,
    ivyConfigurations += JacocoAgent,
    libraryDependencies += jacocoAgent % JacocoAgent,
    stage := {
      val folder = target.value / "stage"
      val toolJars = (tool / Runtime / fullClasspathAsJars).value
      val engineJars = (engine / Runtime / fullClasspathAsJars).value
      val imageBuildJars = (`image-build` / Runtime / fullClasspathAsJars).value
      val agentJar = update.value.select(configurationFilter(JacocoAgent.name)).head
      def jarsInto(name: String, jars: Classpath) = jars.map(_.data).map(jar => jar -> folder / name / jar.getName)
      // An image must not be built from what the tests would refuse.
      noBucketWrites.all(ScopeFilter(inProjects(tool, engine))).value
      noHadoopFileSystems.all(ScopeFilter(inProjects(tool, engine, `image-build`))).value
      IO.delete(folder)
      IO.copy(
        jarsInto("tool", toolJars) ++ jarsInto("engine", engineJars) ++ jarsInto("image-build", imageBuildJars) :+
          (agentJar -> folder / "jacocoagent.jar")
      )
      folder
    }
  )
