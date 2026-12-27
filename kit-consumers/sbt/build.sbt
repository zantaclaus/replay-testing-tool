// A handler's build that takes the kit as a build outside the tool's repository does: as two published jars.
// It shares nothing with the tool's build but the folder `sbt publishKit` fills there.

name := "allocate-order"
organization := "com.example"
version := "1.0.0"
scalaVersion := "2.13.18"
// The kit and the contract are Java 17 class files, so this build needs a JDK 17 or later, and says so.
scalacOptions ++= Seq("-release", "17")

// In a handler repository this is the address of its artifact store.
resolvers += "kit-repo" at (baseDirectory.value / ".." / ".." / "target" / "kit-repo").toURI.toString

libraryDependencies ++= Seq(
  // The kit goes into the image with the handler. The contract does not: the replay JVM supplies it.
  "io.replay" %% "replay-kit" % "1.0.0",
  "io.replay" % "replay-adapter-api" % "1.0.0" % Provided,
  // The handler's own JSON library; the kit brings none.
  "io.circe" %% "circe-generic" % "0.14.17",
  "io.circe" %% "circe-parser" % "0.14.17",
  "org.scalameta" %% "munit" % "1.3.7" % Test
)
