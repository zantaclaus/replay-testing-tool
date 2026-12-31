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

  /** The adapters registered on a class path that holds no test jar. The contract's jar has to be on it: it alone says
    * which version the handlers were built against, and a version that is guessed would let a tool that is too old
    * replay them.
    */
  def classPath(entries: List[Path]): Described =
    Using.resource(ImageClassLoader(entries)): loader =>
      val stated = statedVersion(loader)
      val adapters =
        described(stated.getOrElse(AdapterApi.VERSION), entries, loader, Adapters.registered(loader), handler = None)
      val unstated = Option.when(stated.isEmpty)(DescribeFailure(AdapterFault.NoContract, adapter = None))
      adapters.copy(failures = unstated.toList ++ adapters.failures)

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

  /** A scope of only what `CoverageScope.measuredFor` leaves out, such as test classes and the adapter itself, measures
    * nothing.
    */
  private def measuresSomeClass(adapter: LoadedAdapter, classes: List[String]): Boolean =
    val scope = adapter.description.coverage.measuredFor(adapter.className)
    classes.exists: name =>
      scope.includes.exists(ClassNames.matches(_, name)) && !scope.excludes.exists(ClassNames.matches(_, name))

  /** The version in the contract jar on the class path. */
  private def statedVersion(loader: ClassLoader): Option[Int] =
    Option(loader.getResourceAsStream(AdapterApi.VERSION_RESOURCE))
      .flatMap: resource =>
        val properties = new Properties
        Using.resource(resource)(properties.load)
        Option(properties.getProperty("version")).flatMap(_.toIntOption)
