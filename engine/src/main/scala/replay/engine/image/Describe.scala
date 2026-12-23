package replay.engine.image

import replay.adapter.AdapterApi

import java.nio.file.Path
import java.util.Properties
import scala.util.Using

/** Reads what the adapters say about themselves, without replaying a run, and checks them. The image build runs it over
  * a class path and fails on any failure; the tool runs it over an image.
  */
object Describe:

  /** The adapters the image's manifest lists. With `handler`, that handler's alone. */
  def image(folder: Path, handler: Option[String]): Described =
    Image.open(folder) match
      case None =>
        Described(AdapterApi.VERSION, Nil, List(DescribeFailure(AdapterFault.UnreadableImage, adapter = None)))
      case Some(image) =>
        val listed = image.manifest.handlers.filter(listed => handler.forall(_ == listed.name)).map(_.adapter)
        Using.resource(ImageClassLoader(image.classPath)): loader =>
          described(image.manifest.adapterApi, image.classPath, loader, listed, handler)

  /** The adapters registered on a class path that holds no test jar. With `handler`, that handler's alone. */
  def classPath(entries: List[Path], handler: Option[String]): Described =
    Using.resource(ImageClassLoader(entries)): loader =>
      described(builtAgainst(loader), entries, loader, Adapters.registered(loader), handler)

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
        .filterOrElse(measuresSomeClass(_, classes), AdapterFault.ScopeMatchesNoClass)
        .left
        .map(fault => DescribeFailure(fault, Some(className)))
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
    val scope = adapter.description.coverage
    val excludes =
      scope.excludes ++ List("*Spec", "*Spec$*", "*Test", "*Test$*", adapter.className, s"${adapter.className}$$*")
    classes.exists: name =>
      scope.includes.exists(ClassNames.matches(_, name)) && !excludes.exists(ClassNames.matches(_, name))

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
