package replay.engine.image

import java.nio.file.{Files, Path}
import java.util.jar.JarFile
import scala.jdk.CollectionConverters.*
import scala.jdk.StreamConverters.*
import scala.util.Using

/** The classes of a class path, by name, and the class-name patterns of a coverage scope. */
private[engine] object ClassNames:

  private val suffix = ".class"

  def on(classPath: List[Path]): List[String] =
    classPath.flatMap(entry => if Files.isDirectory(entry) then inFolder(entry) else inJar(entry)).flatMap(name)

  /** Whether a pattern of the JaCoCo agent matches a class name: `*` is any characters, `?` is one. */
  def matches(pattern: String, className: String): Boolean =
    val regex = pattern.flatMap:
      case '*' => ".*"
      case '?' => "."
      case other => java.util.regex.Pattern.quote(other.toString)
    className.matches(regex)

  private def inFolder(folder: Path): List[String] =
    Using.resource(Files.walk(folder))(
      _.toScala(List).map(file => folder.relativize(file).iterator.asScala.mkString("/"))
    )

  private def inJar(jar: Path): List[String] =
    Using.resource(new JarFile(jar.toFile))(_.entries.asScala.map(_.getName).toList)

  private def name(file: String): Option[String] =
    Option.when(file.endsWith(suffix))(file.stripSuffix(suffix).replace('/', '.'))
