package replay.engine.image

import replay.adapter.ReplayAdapter

import java.net.URLClassLoader
import java.nio.file.Path

/** The class loader of an image's jars. All it shares with the engine is the adapter contract: `replay.adapter.*` comes
  * from the engine's loader, so a copy bundled in the image is ignored, and everything else that is not in the image
  * comes from the JDK. The handler's own libraries can therefore not clash with the engine's.
  */
private[engine] object ImageClassLoader:

  private val contract = classOf[ReplayAdapter[?]].getPackageName + "."

  def apply(classPath: List[Path]): URLClassLoader =
    new URLClassLoader(classPath.map(_.toUri.toURL).toArray, ContractAndJdk)

  private object ContractAndJdk extends ClassLoader(ClassLoader.getPlatformClassLoader):
    private val engine = classOf[ReplayAdapter[?]].getClassLoader

    override protected def loadClass(name: String, resolve: Boolean): Class[?] =
      if name.startsWith(contract) then engine.loadClass(name) else super.loadClass(name, resolve)
