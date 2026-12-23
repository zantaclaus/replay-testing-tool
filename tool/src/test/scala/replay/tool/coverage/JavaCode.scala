package replay.tool.coverage

import java.io.{InputStream, OutputStream}
import java.nio.file.{Files, Path}
import java.util.jar.{JarEntry, JarOutputStream}
import javax.tools.ToolProvider
import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Real class files and jars for tests, made with the JDK's own compiler. */
object JavaCode:

  /** Writes the sources, by path, under `sourceRoot`, and compiles them into `classes`. */
  def compile(sources: Map[String, String], sourceRoot: Path, classes: Path): Unit =
    val files = sources.toList.map: (path, text) =>
      val file = sourceRoot.resolve(path)
      Files.createDirectories(file.getParent)
      Files.writeString(file, text).toString
    val arguments = List("-d", classes.toString, "--release", "17") ++ files
    val exit = ToolProvider.getSystemJavaCompiler.run(InputStream.nullInputStream, System.out, System.err, arguments*)
    assert(exit == 0, "the sources of the fixture compile")

  /** Packs the class files under `classes` whose path, such as `com/example/Discount.class`, is wanted. */
  def jar(file: Path, classes: Path)(wanted: String => Boolean): Unit =
    Using.resources(JarOutputStream(Files.newOutputStream(file)), Files.walk(classes)): (jar, walked) =>
      walked.iterator.asScala
        .filter(Files.isRegularFile(_))
        .map(classFile => classFile -> classes.relativize(classFile).iterator.asScala.mkString("/"))
        .filter((_, path) => wanted(path))
        .foreach: (classFile, path) =>
          jar.putNextEntry(JarEntry(path))
          transfer(classFile, jar)
          jar.closeEntry()

  private def transfer(file: Path, to: OutputStream): Unit =
    val _ = Files.copy(file, to)
