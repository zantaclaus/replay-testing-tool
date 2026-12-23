import java.nio.charset.StandardCharsets.ISO_8859_1

import sbt.*
import sbt.Keys.*

/** The build checks of docs/architecture.md section 3. */
object ClassPathChecks {

  val noHadoopFileSystems = taskKey[Unit]("Fails when a Hadoop file system or MapReduce runtime is on a class path")
  val noBucketWrites = taskKey[Unit]("Fails when a class of ours on the class path can write to or delete from S3")

  private val forbiddenJars = Seq("hadoop-aws", "hadoop-hdfs", "hadoop-mapreduce")

  // parquet-hadoop cannot build its read options without one class of this jar on the class path:
  // ParquetReadOptions.Builder calls ParquetInputFormat, which extends MapReduce's FileInputFormat.
  private val neededByParquet = "hadoop-mapreduce-client-core"
  private val bucketWrites = Seq("PutObject", "DeleteObject", "MultipartUpload")

  val hadoopCheck: Seq[Setting[?]] = Seq(
    noHadoopFileSystems := {
      val jars = Seq(Compile, Runtime, Test).map(_ / externalDependencyClasspath).join.value.flatten
      val found = jars
        .map(_.data.getName)
        .filter(name => forbiddenJars.exists(name.startsWith) && !name.startsWith(neededByParquet))
        .distinct
      if (found.nonEmpty) sys.error(s"${name.value}: forbidden on the class path: ${found.mkString(", ")}")
    },
    Test / test := (Test / test).dependsOn(noHadoopFileSystems).value
  )

  /** Looks at the classes we compiled, not at the AWS SDK, which holds every S3 operation. A class file names the
    * methods and types it uses as plain text in its constant pool.
    */
  val readOnlyBucketCheck: Seq[Setting[?]] = Seq(
    noBucketWrites := {
      val ownClasses =
        (Runtime / fullClasspath).value.map(_.data).filter(_.isDirectory).flatMap(dir => (dir ** "*.class").get)
      val writers = ownClasses.filter { classFile =>
        val text = new String(IO.readBytes(classFile), ISO_8859_1)
        bucketWrites.exists(text.contains)
      }
      if (writers.nonEmpty) {
        val names = writers.map(_.getName).mkString(", ")
        sys.error(s"${name.value}: the bucket is read-only, but these classes can write to it: $names")
      }
    },
    Test / test := (Test / test).dependsOn(noBucketWrites).value
  )
}
