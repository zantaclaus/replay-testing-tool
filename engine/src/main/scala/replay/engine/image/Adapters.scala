package replay.engine.image

import replay.adapter.{ReplayAdapter, Rule as AdapterRule}
import replay.domain.{CoverageScope, Description, Rule, RuleKind, RulePattern}
import replay.protocol.{AdapterFault, DescribeFailure}

import java.lang.reflect.{Constructor, InvocationTargetException, Modifier}
import java.nio.charset.StandardCharsets.UTF_8
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** Finds and loads the adapters of a class path. Of whatever the image's code throws, the fault and the class of what
  * was thrown are kept; of its message nothing but the name of a class that is missing.
  */
private[engine] object Adapters:

  /** A fault of one adapter, with the class of what the adapter threw when that is how the fault showed. */
  private final case class Fault(fault: AdapterFault, thrown: Option[String] = None)

  private val nameOfAHandler = "[A-Za-z_][A-Za-z0-9_-]{0,63}".r
  private val nameOfAClass = raw"[\w$$]+(\.[\w$$]+)*".r

  /** The class names registered in `META-INF/services/replay.adapter.ReplayAdapter`, in class-path order. Read here and
    * not by `ServiceLoader`, which reports a class without a usable constructor in a message and not by name.
    */
  def registered(loader: ClassLoader): List[String] =
    loader
      .getResources(s"META-INF/services/${classOf[ReplayAdapter[?]].getName}")
      .asScala
      .toList
      .flatMap(url => Using.resource(url.openStream())(in => new String(in.readAllBytes(), UTF_8)).linesIterator)
      .map(_.takeWhile(_ != '#').trim)
      .filter(_.nonEmpty)
      .distinct

  /** Loads the class, makes the instance that never replays a run, and reads what it says about itself. */
  def load(loader: ClassLoader, className: String): Either[DescribeFailure, LoadedAdapter] =
    val loaded = withContextLoader(loader):
      for
        constructor <- constructor(loader, className)
        adapter <- catching(AdapterFault.AdapterThrew)(constructor.newInstance())
        description <- description(adapter)
      yield LoadedAdapter(className, description, loader, () => constructor.newInstance())
    loaded.left.map(fault => DescribeFailure(fault.fault, Some(className), fault.thrown))

  private def constructor(loader: ClassLoader, className: String): Either[Fault, Constructor[? <: ReplayAdapter[?]]] =
    for
      loaded <- adapterClass(loader, className)
      adapter <- Either.cond(
        classOf[ReplayAdapter[?]].isAssignableFrom(loaded),
        loaded.asSubclass(classOf[ReplayAdapter[?]]),
        Fault(AdapterFault.NotAnAdapter)
      )
      _ <- Either.cond(Modifier.isPublic(adapter.getModifiers), (), Fault(AdapterFault.NoPublicConstructor))
      constructor <- Try(adapter.getConstructor()).toEither.left.map(_ => Fault(AdapterFault.NoPublicConstructor))
    yield constructor

  // Only the registered class itself is reported as not found: a class it needs that is missing is a linkage error.
  private def adapterClass(loader: ClassLoader, className: String): Either[Fault, Class[?]] =
    try Right(Class.forName(className, true, loader))
    catch
      case _: ClassNotFoundException => Left(Fault(AdapterFault.AdapterClassNotFound))
      case thrown: LinkageError => Left(Fault(AdapterFault.AdapterThrew, Some(named(thrown))))

  private def description(adapter: ReplayAdapter[?]): Either[Fault, Description] =
    for
      handler <- catching(AdapterFault.AdapterThrew)(adapter.handler())
      _ <- Either.cond(Option(handler).exists(nameOfAHandler.matches), (), Fault(AdapterFault.InvalidHandlerName))
      taskTypes <- catching(AdapterFault.AdapterThrew)(adapter.taskTypes().asScala.toSet)
      states <- catching(AdapterFault.AdapterThrew)(adapter.states().asScala.toSet)
      // The contract's own types check themselves when they are made, so a bad scope or pattern shows as a throw.
      coverage <- catching(AdapterFault.UnusableCoverageScope):
        val scope = adapter.coverage()
        CoverageScope(scope.includes.asScala.toList, scope.excludes.asScala.toList)
      _ <- Either.cond(coverage.isUsable, (), Fault(AdapterFault.UnusableCoverageScope))
      rules <- catching(AdapterFault.InvalidRulePattern)(adapter.rules().asScala.toList.map(rule))
      _ <- Either.cond(rules.forall(_.isDefined), (), Fault(AdapterFault.InvalidRulePattern))
    yield Description(handler, taskTypes, states, coverage, rules.flatten)

  /** None when the pattern is not one. A rule that is null, or has no kind, throws. */
  private def rule(stated: AdapterRule): Option[Rule] =
    RulePattern.parse(stated.pattern).map(Rule(kind(stated.kind), _, stated.approved, stated.why))

  private def kind(kind: AdapterRule.Kind): RuleKind = kind match
    case AdapterRule.Kind.IGNORE => RuleKind.Ignore
    case AdapterRule.Kind.PRESENCE => RuleKind.Presence
    case AdapterRule.Kind.MASK => RuleKind.Mask
    case AdapterRule.Kind.EXPECTED => RuleKind.Expected

  // Linkage errors are among what a broken image throws, so this is wider than NonFatal.
  private def catching[A](fault: AdapterFault)(imageCode: => A): Either[Fault, A] =
    try Right(imageCode)
    catch
      case reflected: InvocationTargetException => Left(Fault(fault, Option(reflected.getCause).map(named)))
      case thrown @ (_: Exception | _: LinkageError) => Left(Fault(fault, Some(named(thrown))))

  /** The class of what was thrown. When that says a class is missing, the class's name follows: it is the one message
    * that is read, and only when it is shaped like a class name.
    */
  private def named(thrown: Throwable): String =
    val missing = thrown match
      case _: NoClassDefFoundError | _: ClassNotFoundException =>
        Option(thrown.getMessage).map(_.replace('/', '.')).filter(nameOfAClass.matches)
      case _ => None
    (thrown.getClass.getName :: missing.toList).mkString(": ")

  private def withContextLoader[A](loader: ClassLoader)(body: => A): A =
    val thread = Thread.currentThread
    val before = thread.getContextClassLoader
    thread.setContextClassLoader(loader)
    try body
    finally thread.setContextClassLoader(before)
