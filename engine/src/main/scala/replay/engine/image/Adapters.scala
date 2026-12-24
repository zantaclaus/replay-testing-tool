package replay.engine.image

import replay.adapter.{ReplayAdapter, Rule as AdapterRule}
import replay.domain.{CoverageScope, Description, Rule, RuleKind, RulePattern}
import replay.protocol.AdapterFault

import java.lang.reflect.{Constructor, Modifier}
import java.nio.charset.StandardCharsets.UTF_8
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** Finds and loads the adapters of a class path. Whatever the image's code throws, only the fault is kept. */
private[engine] object Adapters:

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
  def load(loader: ClassLoader, className: String): Either[AdapterFault, LoadedAdapter] =
    withContextLoader(loader):
      for
        constructor <- constructor(loader, className)
        adapter <- catching(AdapterFault.AdapterNotLoaded)(constructor.newInstance())
        description <- description(adapter)
      yield LoadedAdapter(className, description, loader, () => constructor.newInstance())

  private def constructor(
      loader: ClassLoader,
      className: String
  ): Either[AdapterFault, Constructor[? <: ReplayAdapter[?]]] =
    for
      loaded <- catching(AdapterFault.AdapterNotLoaded)(Class.forName(className, true, loader))
      adapter <- Either.cond(
        classOf[ReplayAdapter[?]].isAssignableFrom(loaded),
        loaded.asSubclass(classOf[ReplayAdapter[?]]),
        AdapterFault.AdapterNotLoaded
      )
      _ <- Either.cond(Modifier.isPublic(adapter.getModifiers), (), AdapterFault.NoPublicConstructor)
      constructor <- Try(adapter.getConstructor()).toEither.left.map(_ => AdapterFault.NoPublicConstructor)
    yield constructor

  private def description(adapter: ReplayAdapter[?]): Either[AdapterFault, Description] =
    for
      handler <- catching(AdapterFault.AdapterNotLoaded)(adapter.handler())
      taskTypes <- catching(AdapterFault.AdapterNotLoaded)(adapter.taskTypes().asScala.toSet)
      states <- catching(AdapterFault.AdapterNotLoaded)(adapter.states().asScala.toSet)
      // The contract's own types check themselves when they are made, so a bad scope or pattern shows as a throw.
      coverage <- catching(AdapterFault.UnusableCoverageScope):
        val scope = adapter.coverage()
        CoverageScope(scope.includes.asScala.toList, scope.excludes.asScala.toList)
      _ <- Either.cond(coverage.isUsable, (), AdapterFault.UnusableCoverageScope)
      stated <- catching(AdapterFault.InvalidRulePattern)(adapter.rules().asScala.toList)
      rules <- stated.foldRight[Either[AdapterFault, List[Rule]]](Right(Nil)): (rule, rest) =>
        RulePattern
          .parse(rule.pattern)
          .toRight(AdapterFault.InvalidRulePattern)
          .flatMap(pattern => rest.map(Rule(kind(rule.kind), pattern, rule.approved, rule.why) :: _))
    yield Description(handler, taskTypes, states, coverage, rules)

  private def kind(kind: AdapterRule.Kind): RuleKind = kind match
    case AdapterRule.Kind.IGNORE => RuleKind.Ignore
    case AdapterRule.Kind.PRESENCE => RuleKind.Presence
    case AdapterRule.Kind.MASK => RuleKind.Mask
    case AdapterRule.Kind.EXPECTED => RuleKind.Expected

  // Linkage errors are among what a broken image throws, so this is wider than NonFatal.
  private def catching[A](fault: AdapterFault)(imageCode: => A): Either[AdapterFault, A] =
    try Right(imageCode)
    catch case _: Exception | _: LinkageError => Left(fault)

  private def withContextLoader[A](loader: ClassLoader)(body: => A): A =
    val thread = Thread.currentThread
    val before = thread.getContextClassLoader
    thread.setContextClassLoader(loader)
    try body
    finally thread.setContextClassLoader(before)
