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

lazy val `adapter-api` = project
  .settings(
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
  .dependsOn(domain)
  .settings(scalaModule, libraryDependencies += circeParser)

lazy val recording = project
  .dependsOn(domain)
  .settings(
    scalaModule,
    libraryDependencies ++= Seq(parquet, awsS3) ++ hadoopForParquet ++
      (hadoopForParquetWriter ++ testcontainers ++ minioContainer).map(_ % Test)
  )

lazy val engine = project
  .dependsOn(`adapter-api`, protocol, recording)
  .settings(scalaModule, readOnlyBucketCheck)

lazy val `image-build` = project
  .dependsOn(engine)
  .settings(scalaModule, libraryDependencies ++= commonsCompress +: testcontainers.map(_ % Test))

lazy val tool = project
  .dependsOn(protocol, recording % "compile->compile;test->test")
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
      (Seq(munitCatsEffect) ++ testcontainers ++ postgresContainer ++ mysqlContainer ++ minioContainer).map(_ % Test),
    // The API samples and their document are checked against the codecs; the web tests read the same samples.
    Test / javaOptions ++= Seq(
      s"-Dreplay.contract=${(ThisBuild / baseDirectory).value / "contract"}",
      s"-Dreplay.apiDocument=${(ThisBuild / baseDirectory).value / "docs" / "api.md"}"
    )
  )

lazy val sampleHandler = scalaModule ++ Seq(libraryDependencies ++= Seq(circeCore, circeGeneric, circeParser))

lazy val `sample-handler-v1` = project.dependsOn(`adapter-api` % Provided).settings(sampleHandler)
lazy val `sample-handler-v2` = project.dependsOn(`adapter-api` % Provided).settings(sampleHandler)
lazy val `sample-handler-v2-approved` = project.dependsOn(`adapter-api` % Provided).settings(sampleHandler)

lazy val `mock-data` = project
  .dependsOn(`sample-handler-v1`, recording)
  .settings(
    scalaModule,
    libraryDependencies ++= (mysql +: hadoopForParquetWriter) ++
      (testcontainers ++ mysqlContainer ++ minioContainer).map(_ % Test)
  )

lazy val JacocoAgent = config("jacocoAgent").hide
lazy val stage =
  taskKey[File]("Lays out what the tool's Docker image copies: the tool, the engine class path, the JaCoCo agent")

lazy val root = project
  .in(file("."))
  .aggregate(
    `adapter-api`,
    domain,
    protocol,
    recording,
    engine,
    `image-build`,
    tool,
    `sample-handler-v1`,
    `sample-handler-v2`,
    `sample-handler-v2-approved`,
    `mock-data`
  )
  .settings(
    name := "replay-tool",
    publish / skip := true,
    ivyConfigurations += JacocoAgent,
    libraryDependencies += jacocoAgent % JacocoAgent,
    stage := {
      val folder = target.value / "stage"
      val toolJars = (tool / Runtime / fullClasspathAsJars).value
      val engineJars = (engine / Runtime / fullClasspathAsJars).value
      val agentJar = update.value.select(configurationFilter(JacocoAgent.name)).head
      def jarsInto(name: String, jars: Classpath) = jars.map(_.data).map(jar => jar -> folder / name / jar.getName)
      IO.delete(folder)
      IO.copy(jarsInto("tool", toolJars) ++ jarsInto("engine", engineJars) :+ (agentJar -> folder / "jacocoagent.jar"))
      folder
    }
  )
