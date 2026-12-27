package replay.engine.image

import io.circe.parser.decode
import io.circe.syntax.*
import munit.FunSuite
import replay.adapter.AdapterApi
import replay.domain.{CoverageScope, Description, ImageHandler, RuleKind}
import replay.engine.fixture.Values.approved
import replay.engine.fixture.{EchoHandler, FixtureJar, ImageFolder}
import replay.protocol.{AdapterFault, DescribeFailure, Described, DescribedHandler}

import java.nio.file.{Files, Path}

class DescribeSpec extends FunSuite:

  /** The source of an adapter that is as it should be but for `members`, which replace or add to its own. */
  private def adapter(className: String, handler: String = "orders", members: String = ""): (String, String) =
    val (packageName, simpleName) = className.splitAt(className.lastIndexOf('.'))
    className -> s"""
      package $packageName;

      import java.util.List;
      import java.util.Set;
      import replay.adapter.CoverageScope;
      import replay.adapter.RecordedCalls;
      import replay.adapter.ReplayAdapter;
      import replay.adapter.Rule;

      public final class ${simpleName.drop(1)} implements ReplayAdapter<String> {
        public String handler() { return "$handler"; }
        public Set<String> states() { return Set.of("DONE"); }
        public String input(String recordedInput) { return recordedInput; }
        public String replay(String input, RecordedCalls calls) { return input; }
        $members
      }
    """

  private val handlerClass = "orders.Orders" -> "package orders; public final class Orders {}"

  private def described(registered: List[String], sources: (String, String)*): Described =
    val jar = FixtureJar.build(Files.createTempDirectory("described"), sources.toMap + handlerClass, registered)
    Describe.classPath(List(jar, FixtureJar.contract))

  private def faults(described: Described): List[(String, Option[String])] =
    described.failures.map(failure => (failure.fault.word, failure.adapter))

  private def threw(className: String, thrown: String): DescribeFailure =
    DescribeFailure(AdapterFault.AdapterThrew, Some(className), Some(thrown))

  private lazy val echoJar: Path = EchoHandler.jar(Files.createTempDirectory("echo"))

  test("a class path is described by the adapters registered on it: handler, task types, states, scope and rules"):
    val echo = Describe.classPath(List(echoJar, FixtureJar.contract))

    assertEquals(echo.failures, Nil)
    assertEquals(
      echo.handlers,
      List(
        DescribedHandler(
          "fixture.EchoAdapter",
          Description(
            handler = "echo",
            taskTypes = Set("echo"),
            states = Set("DONE"),
            coverage = CoverageScope(includes = List("fixture.*"), excludes = Nil),
            rules =
              List(approved(RuleKind.Ignore, "call:*.*:request/traceId").copy(why = "a trace id is generated per run"))
          )
        )
      )
    )

  test("the contract version is the one the contract jar on the class path states"):
    val statingVersion7 = Files.createTempDirectory("contract")
    Files.createDirectories(statingVersion7.resolve("META-INF"))
    Files.writeString(statingVersion7.resolve(AdapterApi.VERSION_RESOURCE), "version=7\n")

    assertEquals(Describe.classPath(List(echoJar, statingVersion7)).adapterApi, 7)
    assertEquals(Describe.classPath(List(echoJar, FixtureJar.contract)).adapterApi, AdapterApi.VERSION)

  test("a class path that does not state the contract version is a fault of the whole image"):
    assertEquals(
      faults(Describe.classPath(List(echoJar))),
      List(("no replay-adapter-api jar on the class path", None))
    )

  test("an image is described by the adapters its manifest lists"):
    val image = ImageFolder.echo(Files.createTempDirectory("image"))

    val echo = Describe.image(image, handler = "echo")

    assertEquals(echo.failures, Nil)
    assertEquals(
      echo.handlers.map(handler => (handler.adapter, handler.description.handler)),
      List(("fixture.EchoAdapter", "echo"))
    )

  test("a handler the image does not hold has no adapter"):
    val image = ImageFolder.echo(Files.createTempDirectory("image"))

    assertEquals(faults(Describe.image(image, handler = "release-order")), List(("no adapter", None)))

  test("a handler the manifest lists with an adapter that says it is for another handler has no adapter"):
    val image = ImageFolder.create(
      Files.createTempDirectory("image"),
      EchoHandler.jar(Files.createTempDirectory("echo")),
      ImageFolder.manifest(List(ImageHandler("release-order", EchoHandler.AdapterClass)))
    )

    val releaseOrder = Describe.image(image, handler = "release-order")

    assertEquals(releaseOrder.handlers, Nil)
    assertEquals(faults(releaseOrder), List(("no adapter", None)))

  test("a folder without a manifest is an unreadable image"):
    assertEquals(
      faults(Describe.image(Files.createTempDirectory("empty"), handler = "echo")),
      List(("unreadable image", None))
    )

  test("a class path with no registered adapter has no adapter"):
    assertEquals(faults(described(registered = Nil, adapter("orders.OrdersReplay"))), List(("no adapter", None)))

  test("a registered class that is not on the class path is not found, named by the class"):
    assertEquals(
      faults(described(registered = List("orders.Gone"))),
      List(("adapter class not found", Some("orders.Gone")), ("no adapter", None))
    )

  test("a registered class that is not an adapter is named as no ReplayAdapter"):
    assertEquals(
      faults(described(registered = List("orders.Orders"))).head,
      ("not a ReplayAdapter", Some("orders.Orders"))
    )

  test("an adapter whose constructor throws is named with the class of what it threw"):
    val throwing = adapter(
      "orders.OrdersReplay",
      members = """public OrdersReplay() { throw new IllegalStateException("no region"); }"""
    )

    assertEquals(
      described(List("orders.OrdersReplay"), throwing).failures.head,
      threw("orders.OrdersReplay", "java.lang.IllegalStateException")
    )

  test("an adapter whose method throws an Error, as a missing implementation does, is named with its class"):
    val unfinished = adapter(
      "orders.OrdersReplay",
      members = """
      public Set<String> taskTypes() { throw new AssertionError("not written yet"); }"""
    )

    assertEquals(
      described(List("orders.OrdersReplay"), unfinished).failures.head,
      threw("orders.OrdersReplay", "java.lang.AssertionError")
    )

  test("an adapter that needs a class the class path does not hold is named with the missing class"):
    val needingJson = adapter("orders.OrdersReplay", members = "private final json.Mapper mapper = new json.Mapper();")
    val jar = FixtureJar.build(
      Files.createTempDirectory("described"),
      Map(needingJson, handlerClass),
      registered = List("orders.OrdersReplay"),
      leftOut = Map("json.Mapper" -> "package json; public final class Mapper {}")
    )

    assertEquals(
      Describe.classPath(List(jar, FixtureJar.contract)).failures.head,
      threw("orders.OrdersReplay", "java.lang.NoClassDefFoundError: json.Mapper")
    )

  test("an adapter whose static initialiser throws is named with the class of what that threw"):
    val badRule = adapter(
      "orders.OrdersReplay",
      members = """
      private static final Rule TOTAL = Rule.ignore("state:/lines/0/total").approved("agreed");
      public List<Rule> rules() { return List.of(TOTAL); }"""
    )

    assertEquals(
      described(List("orders.OrdersReplay"), badRule).failures.head,
      threw("orders.OrdersReplay", "java.lang.ExceptionInInitializerError: replay.adapter.InvalidRule")
    )

  for name <- List("Refund Payment!", "", "orders/eu") do
    test(s"an adapter whose handler name is '$name' is named: it is not shaped like a name"):
      assertEquals(
        faults(described(List("orders.OrdersReplay"), adapter("orders.OrdersReplay", handler = name))).head,
        ("invalid handler name", Some("orders.OrdersReplay"))
      )

  test("an adapter without a public no-argument constructor is named"):
    val withArgument = adapter("orders.OrdersReplay", members = "public OrdersReplay(String region) {}")

    assertEquals(
      faults(described(List("orders.OrdersReplay"), withArgument)).head,
      ("no public no-argument constructor", Some("orders.OrdersReplay"))
    )

  test("two adapters with the same handler name are both named"):
    val twice = described(
      List("orders.OrdersReplay", "orders.OrdersReplayAgain"),
      adapter("orders.OrdersReplay"),
      adapter("orders.OrdersReplayAgain")
    )

    assertEquals(
      faults(twice).sorted,
      List(
        ("duplicate handler name", Some("orders.OrdersReplay")),
        ("duplicate handler name", Some("orders.OrdersReplayAgain"))
      )
    )

  test("an adapter with an invalid rule pattern is named"):
    val indexInPattern = adapter(
      "orders.OrdersReplay",
      members =
        """public List<Rule> rules() { return List.of(Rule.ignore("state:/lines/0/total").approved("agreed")); }"""
    )

    assertEquals(
      faults(described(List("orders.OrdersReplay"), indexInPattern)).head,
      ("invalid rule pattern", Some("orders.OrdersReplay"))
    )

  for (what, rules) <- List(
      ("has no kind", """List.of(new Rule(null, "state:/total", true, "agreed"))"""),
      ("is null", "java.util.Arrays.asList((Rule) null)")
    )
  do
    test(s"an adapter with a rule that $what is named, as one with an invalid rule pattern is"):
      val broken = adapter("orders.OrdersReplay", members = s"public List<Rule> rules() { return $rules; }")

      assertEquals(
        faults(described(List("orders.OrdersReplay"), broken)).head,
        ("invalid rule pattern", Some("orders.OrdersReplay"))
      )

  for (what, scope) <- List(
      ("includes nothing", "new CoverageScope(List.of(), List.of())"),
      ("holds an entry the agent cannot take", """new CoverageScope(List.of("orders.*,output=file"), List.of())""")
    )
  do
    test(s"an adapter whose coverage scope $what is named"):
      val unusable =
        adapter("orders.OrdersReplay", members = s"public CoverageScope coverage() { return $scope; }")

      assertEquals(
        faults(described(List("orders.OrdersReplay"), unusable)).head,
        ("unusable coverage scope", Some("orders.OrdersReplay"))
      )

  test("an adapter whose coverage scope matches no class is named"):
    val elsewhere = adapter(
      "orders.OrdersReplay",
      members = """public CoverageScope coverage() { return CoverageScope.packages("billing"); }"""
    )

    assertEquals(
      faults(described(List("orders.OrdersReplay"), elsewhere)).head,
      ("coverage scope matches no class", Some("orders.OrdersReplay"))
    )

  test("an adapter alone in its package measures nothing: the adapter itself and test classes do not count"):
    val alone = described(
      List("replayed.OrdersReplay"),
      adapter("replayed.OrdersReplay"),
      "replayed.OrdersSpec" -> "package replayed; public final class OrdersSpec {}"
    )

    assertEquals(faults(alone).head, ("coverage scope matches no class", Some("replayed.OrdersReplay")))

  test("an adapter that throws when asked about itself is named with the class of what it threw, never its message"):
    val throwing = adapter(
      "orders.OrdersReplay",
      members = """public Set<String> taskTypes() { throw new IllegalStateException("ada@example.com"); }"""
    )

    val result = described(List("orders.OrdersReplay"), throwing)

    assertEquals(result.failures.head, threw("orders.OrdersReplay", "java.lang.IllegalStateException"))
    assert(!result.asJson.noSpaces.contains("ada@example.com"))

  test("the adapters that are in order are described beside the one that is not"):
    val mixed = described(
      List("orders.OrdersReplay", "orders.Gone"),
      adapter("orders.OrdersReplay")
    )

    assertEquals(mixed.handlers.map(_.description.handler), List("orders"))
    assertEquals(faults(mixed), List(("adapter class not found", Some("orders.Gone"))))

  test("what is described is written and read back as JSON, a fault of the whole image without a class"):
    val written = Described(
      adapterApi = 1,
      handlers = Describe.classPath(List(echoJar, FixtureJar.contract)).handlers,
      failures = List(
        DescribeFailure(AdapterFault.NoAdapter, adapter = None),
        DescribeFailure(AdapterFault.DuplicateHandler, Some("a.B")),
        threw("a.C", "java.lang.IllegalStateException")
      )
    )

    assertEquals(decode[Described](written.asJson.noSpaces), Right(written))
    assertEquals(
      written.asJson.hcursor.downField("failures").focus.map(_.noSpaces),
      Some(
        """[{"fault":"no adapter"},{"fault":"duplicate handler name","adapter":"a.B"},""" +
          """{"fault":"adapter threw","adapter":"a.C","thrown":"java.lang.IllegalStateException"}]"""
      )
    )

  test("the manifest's handler list is what replay mode loads"):
    val image = ImageFolder.echo(Files.createTempDirectory("image"))

    assertEquals(Image.open(image).map(_.manifest.handlers), Some(List(ImageHandler("echo", EchoHandler.AdapterClass))))
