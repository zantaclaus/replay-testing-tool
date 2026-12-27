package replay.engine.fixture

import java.nio.file.Path

/** A handler jar as an image would hold it. Its handler `echo` asks `ledger.lookup` with its input and returns the
  * answer. The jar also bundles two classes that must not matter: its own, incompatible `replay.adapter.ReplayAdapter`,
  * and a class named like the engine's JSON library, whose answer the handler puts in its output. The output also says
  * whether the thread's context class loader is the one that loaded the handler.
  */
object EchoHandler:

  val AdapterClass = "fixture.EchoAdapter"

  /** What the bundled `io.circe.Json` answers; the engine's own class of that name has no such method. */
  val OwnLibrary = "the image's own"

  /** What the handler returns for an answer of the ledger. */
  def output(answer: String, onLaneThread: Boolean): String =
    s"""{"answer":$answer,"library":"$OwnLibrary","contextLoaderIsOwn":$onLaneThread}"""

  def jar(folder: Path): Path = FixtureJar.build(
    folder,
    sources = Map(AdapterClass -> adapter, "fixture.Echo" -> handler),
    registered = List(AdapterClass),
    bundled = Map("replay.adapter.ReplayAdapter" -> bundledContract, "io.circe.Json" -> bundledLibrary)
  )

  private val adapter = """
    package fixture;

    import java.util.List;
    import java.util.Set;
    import replay.adapter.RecordedCalls;
    import replay.adapter.ReplayAdapter;
    import replay.adapter.Rule;

    public final class EchoAdapter implements ReplayAdapter<String> {
      public String handler() { return "echo"; }
      public Set<String> states() { return Set.of("DONE"); }
      public String input(String recordedInput) { return recordedInput; }
      public String replay(String input, RecordedCalls calls) {
        return new Echo(request -> calls.answer("ledger", "lookup", request)).handle(input);
      }
      public List<Rule> rules() {
        return List.of(Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per run"));
      }
    }
  """

  private val handler = """
    package fixture;

    import java.util.function.UnaryOperator;

    public final class Echo {
      private final UnaryOperator<String> ledger;
      public Echo(UnaryOperator<String> ledger) { this.ledger = ledger; }
      public String handle(String input) {
        boolean contextLoaderIsOwn = Thread.currentThread().getContextClassLoader() == Echo.class.getClassLoader();
        return "{\"answer\":" + ledger.apply(input) + ",\"library\":\"" + io.circe.Json.name()
            + "\",\"contextLoaderIsOwn\":" + contextLoaderIsOwn + "}";
      }
    }
  """

  private val bundledContract = """
    package replay.adapter;

    public interface ReplayAdapter { String bundledCopy(); }
  """

  private val bundledLibrary = s"""
    package io.circe;

    public final class Json {
      public static String name() { return "$OwnLibrary"; }
    }
  """
