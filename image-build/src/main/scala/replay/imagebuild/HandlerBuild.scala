package replay.imagebuild

import replay.adapter.AdapterApi
import replay.domain.Commit

import java.nio.file.{Files, Path}
import java.util.jar.JarFile
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** What a handler repository's build made, as its CI hands it over.
  *
  * @param commit
  *   the commit the jars were built from
  * @param classPath
  *   the jars the handler runs on, in loading order, and the adapter-api jar they were compiled against. Test jars may
  *   be among them
  * @param testJars
  *   jars the image holds but no replay loads
  */
final case class HandlerBuild(
    commit: Commit,
    classPath: List[Path],
    testJars: List[Path],
    sourceRoots: List[SourceRoot]
):

  /** What is wrong with the first file that cannot go into an image. Ask before anything else. */
  def problem: Option[String] =
    (classPath ++ testJars)
      .find(!HandlerBuild.isJar(_))
      .map(file => s"$file is not a jar file")
      .orElse(sourceRoots.find(root => !Files.isDirectory(root.folder)).map(root => s"${root.folder} is not a folder"))

  /** The class path the adapters are described on. The adapter-api jar stays on it: it states the version the handlers
    * were compiled against.
    */
  def describedClassPath: List[Path] = classPath.filterNot(testJars.contains)

  /** The class path of a replay. The replay JVM supplies the contract itself, so the adapter-api jar is left out. */
  lazy val replayClassPath: List[Path] = describedClassPath.filterNot(HandlerBuild.isContract)

  /** The jars of the image: the class path of a replay, then the test jars. */
  lazy val imageJars: List[ImageJar] = ImageJar.placed(replayClassPath ++ testJars)

object HandlerBuild:

  private val contractClasses = classOf[AdapterApi].getPackageName.replace('.', '/') + "/"

  private def isJar(file: Path): Boolean = Try(entries(file)).isSuccess

  /** The adapter-api jar and nothing else: a handler jar that bundles a copy of the contract next to its own classes
    * stays in the image, where the replay JVM ignores the copy.
    */
  private def isContract(jar: Path): Boolean =
    val names = entries(jar)
    names.contains(AdapterApi.VERSION_RESOURCE) &&
    names.filter(_.endsWith(".class")).forall(_.startsWith(contractClasses))

  private def entries(jar: Path): List[String] =
    Using.resource(new JarFile(jar.toFile))(_.entries.asScala.map(_.getName).toList)
