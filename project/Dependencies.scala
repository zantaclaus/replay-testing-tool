import sbt.*

object Dependencies {

  val scala3 = "3.3.9"
  val scala213 = "2.13.18"

  private object V {
    val awsSdk = "2.61.6"
    val catsEffect = "3.7.1"
    val circe = "0.14.17"
    val commonsCollections = "4.4"
    val commonsCompress = "1.28.0"
    val doobie = "1.0.0-RC12"
    val flyway = "13.15.0"
    val fs2 = "3.16.0"
    val hadoop = "3.5.0"
    val hadoopThirdparty = "1.5.0"
    val http4s = "0.23.39"
    val jacoco = "0.8.16"
    val log4cats = "2.8.0"
    val logback = "1.6.10"
    val munit = "1.3.7"
    val munitCatsEffect = "2.2.1"
    val mysql = "26.10.0"
    val parquet = "1.18.2"
    val postgresql = "42.7.15"
    val slf4j = "1.7.36"
    val testcontainers = "2.0.5"
    val testcontainersScala = "0.44.1"
    val woodstox = "5.4.0"
  }

  val circeCore = "io.circe" %% "circe-core" % V.circe
  val circeGeneric = "io.circe" %% "circe-generic" % V.circe
  val circeParser = "io.circe" %% "circe-parser" % V.circe

  val catsEffect = "org.typelevel" %% "cats-effect" % V.catsEffect
  val catsEffectTestkit = "org.typelevel" %% "cats-effect-testkit" % V.catsEffect
  val fs2Io = "co.fs2" %% "fs2-io" % V.fs2
  val http4s =
    Seq("ember-server", "ember-client", "circe", "dsl").map(part => "org.http4s" %% s"http4s-$part" % V.http4s)
  val doobie = Seq("core", "hikari", "postgres").map(part => "org.tpolecat" %% s"doobie-$part" % V.doobie)
  val postgresql = "org.postgresql" % "postgresql" % V.postgresql
  val flyway = Seq("flyway-core", "flyway-database-postgresql").map(name => "org.flywaydb" % name % V.flyway)
  val logging = Seq(
    "ch.qos.logback" % "logback-classic" % V.logback,
    "org.typelevel" %% "log4cats-slf4j" % V.log4cats
  )

  val awsS3 = "software.amazon.awssdk" % "s3" % V.awsSdk
  val parquet = "org.apache.parquet" % "parquet-hadoop" % V.parquet
  // parquet-hadoop links against these two jars even when it reads from an InputFile with its own configuration and
  // codec: ParquetReadOptions loads ParquetInputFormat, which extends MapReduce's FileInputFormat, and that loads
  // classes of hadoop-common. Nothing of Hadoop runs, so none of its own dependencies come along.
  val hadoopForParquet = Seq(
    ("org.apache.hadoop" % "hadoop-common" % V.hadoop).excludeAll(ExclusionRule()),
    ("org.apache.hadoop" % "hadoop-mapreduce-client-core" % V.hadoop).excludeAll(ExclusionRule())
  )
  // ParquetWriter does make a Hadoop Configuration, which needs these. Only code that writes Parquet takes them.
  val hadoopForParquetWriter = Seq(
    "org.apache.hadoop.thirdparty" % "hadoop-shaded-guava" % V.hadoopThirdparty,
    "com.fasterxml.woodstox" % "woodstox-core" % V.woodstox,
    "org.apache.commons" % "commons-collections4" % V.commonsCollections
  )

  // The replay JVM logs nothing: what parquet and the AWS SDK would log goes nowhere, and SLF4J prints no notice about
  // a missing binding. The version is that of the slf4j-api those libraries bring.
  val slf4jNop = "org.slf4j" % "slf4j-nop" % V.slf4j

  val commonsCompress = "org.apache.commons" % "commons-compress" % V.commonsCompress
  val mysql = "com.mysql" % "mysql-connector-j" % V.mysql
  // Brings ASM, the version it reads class files with itself. The tool reads them with the same one.
  val jacocoCore = "org.jacoco" % "org.jacoco.core" % V.jacoco
  val jacocoAgent = ("org.jacoco" % "org.jacoco.agent" % V.jacoco).classifier("runtime")

  val munit = "org.scalameta" %% "munit" % V.munit
  val munitCatsEffect = "org.typelevel" %% "munit-cats-effect" % V.munitCatsEffect
  val scala3Library = "org.scala-lang" %% "scala3-library" % scala3

  private def container(name: String) = Seq(
    "com.dimafeng" %% s"testcontainers-scala-$name" % V.testcontainersScala,
    "org.testcontainers" % s"testcontainers-$name" % V.testcontainers
  )
  val testcontainers = Seq(
    "com.dimafeng" %% "testcontainers-scala-munit" % V.testcontainersScala,
    "org.testcontainers" % "testcontainers" % V.testcontainers
  )
  val postgresContainer = container("postgresql")
  val mysqlContainer = container("mysql")
  val minioContainer = container("minio")
}
