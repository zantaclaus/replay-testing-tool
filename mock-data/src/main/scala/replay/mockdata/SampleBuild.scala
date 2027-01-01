package replay.mockdata

import replay.adapter.{RecordedCalls, ReplayAdapter}

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.ServiceLoader
import scala.jdk.CollectionConverters.*

/** One build of the sample handler, loaded from its class path into a class loader of its own, as the replay JVM loads
  * an image. The sample handler is compiled with another Scala than the generator, so the two share the adapter
  * contract and nothing else, and a handler is run through its adapter, with JSON in and JSON out.
  */
private[mockdata] final class SampleBuild private (adapters: Map[String, ReplayAdapter[?]]):

  /** Has a handler of the build handle an input, with `calls` standing for the services it calls.
    *
    * @return
    *   the output as the handler writes it
    */
  def replay(handler: SampleHandler, input: String, calls: RecordedCalls): String = adapters(handler.name) match
    case adapter: ReplayAdapter[read] => adapter.replay(adapter.input(input), calls)

private[mockdata] object SampleBuild:

  /** The build the recorded runs come from. */
  lazy val v1: SampleBuild = named("replay.sampleHandlerV1")

  /** The build whose class path a system property holds. `mock-data/build.gradle.kts` sets it for the `run` task and
    * for the tests.
    */
  def named(property: String): SampleBuild =
    val classPath =
      sys.props.getOrElse(property, throw new IllegalStateException(s"$property is not set: run with Gradle"))
    val loader = new URLClassLoader(classPath.split(File.pathSeparator).map(Path.of(_).toUri.toURL), ContractAndJdk)
    val adapters = ServiceLoader.load(classOf[ReplayAdapter[?]], loader).asScala
    new SampleBuild(adapters.map(adapter => adapter.handler -> adapter).toMap)

  // The contract comes from the generator's own loader, so that an adapter of the build is a `ReplayAdapter` here.
  private object ContractAndJdk extends ClassLoader(ClassLoader.getPlatformClassLoader):
    private val contract = classOf[ReplayAdapter[?]].getPackageName + "."
    private val generator = classOf[ReplayAdapter[?]].getClassLoader

    override protected def loadClass(name: String, resolve: Boolean): Class[?] =
      if name.startsWith(contract) then generator.loadClass(name) else super.loadClass(name, resolve)
