package replay.engine.image

import replay.adapter.AdapterApi
import replay.protocol.{AdapterFault, DescribeFailure, Described, DescribedHandler}

import java.nio.file.Path
import java.util.Properties
import scala.util.Using

/** Reads what the adapters say about themselves, without replaying a run, and checks them. The image build runs it over
  * a class path and fails on any failure; the tool runs it over an image.
  */
object Describe:

  /** The adapter the image's manifest lists for `handler`. */
  def image(folder: Path, handler: String): Described =
    Image.open(folder) match
      case None =>
        Described(AdapterApi.VERSION, Nil, List(DescribeFailure(AdapterFault.UnreadableImage, adapter = None)))
      case Some(image) =>
        val listed = image.manifest.handlers.filter(_.name == handler).map(_.adapter)
        Using.resource(ImageClassLoader(image.classPath)): loader =>
          described(image.manifest.adapterApi, image.classPath, loader, listed, Some(handler))

  /** The adapters registered on a class path that holds no test jar. */
  def classPath(entries: List[Path]): Described =
    Using.resource(ImageClassLoader(entries)): loader =>
      described(builtAgainst(loader), entries, loader, Adapters.registered(loader), handler = None)

  /** @param handler
    *   the one handler asked for: an adapter that says it is for another is left out. None for every adapter
    */
  private def described(
      adapterApi: Int,
      classPath: List[Path],
      loader: ClassLoader,
      adapterClasses: List[String],
      handler: Option[String]
  ): Described =
    lazy val classes = ClassNames.on(classPath)
    val loaded = adapterClasses.map: className =>
      Adapters
        .load(loader, className)
        .filterOrElse(measuresSomeClass(_, classes), DescribeFailure(AdapterFault.ScopeMatchesNoClass, Some(className)))
    val asked = loaded.collect { case Right(adapter) if handler.forall(_ == adapter.description.handler) => adapter }
    val sameName = asked.groupBy(_.description.handler).values.filter(_.size > 1).flatten
    val missing = Option.when(asked.isEmpty)(DescribeFailure(AdapterFault.NoAdapter, adapter = None))
    Described(
      adapterApi,
      asked.map(adapter => DescribedHandler(adapter.className, adapter.description)),
      loaded.collect { case Left(failure) => failure } ++
        sameName.map(adapter => DescribeFailure(AdapterFault.DuplicateHandler, Some(adapter.className))) ++
        missing
    )

  /** The tool never measures test classes or the adapter itself, so a scope of only those measures nothing. */
  private def measuresSomeClass(adapter: LoadedAdapter, classes: List[String]): Boolean =
    val scope = adapter.description.coverage.measuredFor(adapter.className)
    classes.exists: name =>
      scope.includes.exists(ClassNames.matches(_, name)) && !scope.excludes.exists(ClassNames.matches(_, name))

  /** The version in the contract jar on the class path. Without one there, the handlers were built against the engine's
    * own.
    */
  private def builtAgainst(loader: ClassLoader): Int =
    Option(loader.getResourceAsStream(AdapterApi.VERSION_RESOURCE))
      .flatMap: resource =>
        val properties = new Properties
        Using.resource(resource)(properties.load)
        Option(properties.getProperty("version")).flatMap(_.toIntOption)
      .getOrElse(AdapterApi.VERSION)
