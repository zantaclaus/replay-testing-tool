package replay.engine.fixture

import replay.adapter.ReplayAdapter

import java.io.{ByteArrayOutputStream, File, InputStream}
import java.nio.file.{Files, Path}
import java.util.jar.{JarEntry, JarOutputStream}
import javax.tools.ToolProvider
import scala.jdk.CollectionConverters.*
import scala.jdk.StreamConverters.*
import scala.util.Using

/** Builds a handler jar the way another repository would: Java sources compiled against the adapter contract, with the
  * adapters it registers.
  */
object FixtureJar:

  /** The contract as a build has it on its class path. */
  val contract: Path = Path.of(classOf[ReplayAdapter[?]].getProtectionDomain.getCodeSource.getLocation.toURI)

  /** @param sources
    *   Java source text by fully qualified class name
    * @param bundled
    *   sources of what the jar brings along, compiled on their own; the other sources may use them
    * @param leftOut
    *   sources the others may use too, of classes the jar does not hold: a dependency missing from the class path
    */
  def build(
      folder: Path,
      sources: Map[String, String],
      registered: List[String] = Nil,
      bundled: Map[String, String] = Map.empty,
      leftOut: Map[String, String] = Map.empty
  ): Path =
    val bundledClasses = compile(folder.resolve("bundled"), bundled, classPath = Nil)
    val leftOutClasses = compile(folder.resolve("left-out"), leftOut, classPath = Nil)
    val classes =
      compile(folder.resolve("handler"), sources, classPath = List(contract, bundledClasses, leftOutClasses))
    if registered.nonEmpty then
      val services = Files.createDirectories(classes.resolve("META-INF/services"))
      val _ = Files.write(services.resolve(classOf[ReplayAdapter[?]].getName), registered.asJava)
    jar(List(classes, bundledClasses), folder.resolve("fixture-handler.jar"))

  /** The folder of the compiled classes. */
  private def compile(folder: Path, sources: Map[String, String], classPath: List[Path]): Path =
    val classes = Files.createDirectories(folder.resolve("classes"))
    val files = sources.toList.map: (className, text) =>
      val file = folder.resolve("src").resolve(className.replace('.', '/') + ".java")
      Files.createDirectories(file.getParent)
      Files.writeString(file, text).toString
    if files.nonEmpty then
      val arguments = List("-d", classes.toString, "-cp", classPath.mkString(File.pathSeparator)) ++ files
      val messages = new ByteArrayOutputStream
      val status = ToolProvider.getSystemJavaCompiler.run(InputStream.nullInputStream(), messages, messages, arguments*)
      if status != 0 then throw new AssertionError(s"the fixture does not compile: $messages")
    classes

  private def jar(roots: List[Path], target: Path): Path =
    Using.resource(new JarOutputStream(Files.newOutputStream(target))): out =>
      for
        root <- roots
        file <- Using.resource(Files.walk(root))(_.toScala(List))
        if Files.isRegularFile(file)
      do
        out.putNextEntry(new JarEntry(root.relativize(file).iterator.asScala.mkString("/")))
        out.write(Files.readAllBytes(file))
        out.closeEntry()
    target
