# The adapter: how a handler is connected to the Replay Tool

An adapter is one small class that sits next to a handler and tells the tool four things: what the handler is called,
which recorded runs are its own, how to turn a recorded input into the handler's input, and how to run the handler with
its calls answered from the recording. Everything else has a default.

The contract is the jar `io.replay:replay-adapter-api`, package `replay.adapter`: plain Java 17, no dependencies. The
Javadoc of that jar is the reference; this document explains the design and ends with the guide
[Add a handler](#add-a-handler).

## The interface

Five public types. A handler team implements one (`ReplayAdapter`), calls one (`RecordedCalls`) and builds `Rule`
values. `CoverageScope` is touched only to override a default, and `AdapterApi` holds the contract's version for the
tool's own use.

```java
public interface ReplayAdapter<I> {
  String handler();                                    // "allocate-order", unique within an image
  Set<String> states();                                // recorded final states this handler knows
  I input(String recordedInput) throws Exception;      // a throw here is `bad input`
  String replay(I input, RecordedCalls calls) throws Exception;   // a throw here is a `new-path error`

  default Set<String> taskTypes() { return Set.of(handler()); }
  default CoverageScope coverage() { return CoverageScope.packageOf(getClass()); }
  default List<Rule> rules() { return List.of(); }
}

@FunctionalInterface
public interface RecordedCalls {
  String answer(String service, String operation, String request);
}

public record Rule(Kind kind, String pattern, boolean approved, String why) {
  public enum Kind { IGNORE, PRESENCE, MASK, EXPECTED }
  public static Draft ignore(String pattern);          // likewise presence, mask, expected
  public record Draft(Kind kind, String pattern) {
    public Rule approved(String why);
    public Rule proposed(String why);
  }
}

public record CoverageScope(List<String> includes, List<String> excludes) {
  public static CoverageScope packageOf(Class<?> type);
  public static CoverageScope packages(String... names);
  public CoverageScope withClasses(String... classNames);
  public CoverageScope excluding(String... patterns);
}

public final class AdapterApi {
  public static final int VERSION = 1;
  public static final String VERSION_RESOURCE = "META-INF/replay-adapter-api.properties";   // version=1
}
```

Inputs, requests, answers and outputs cross the boundary as JSON text, in the shape production recorded them.

## The sample adapter

The adapter of the sample handler `allocate-order` (v2), as it stands in `sample-handler-v2`. The handler takes four
clients in its constructor, `InventoryClient.lookup`, `QuotaClient.reserve`, `PricingClient.quote` and
`FraudClient.screen`, each a trait with one method, and has circe codecs for its own types.

```scala
package com.example.allocation

import io.circe.parser.decode
import io.circe.syntax.*
import io.circe.{Decoder, Encoder}
import replay.adapter.{RecordedCalls, ReplayAdapter, Rule}

final class AllocateOrderReplay extends ReplayAdapter[Order]:

  def handler: String = "allocate-order"

  def states: java.util.Set[String] = java.util.Set.of("ALLOCATED", "PARTIALLY_ALLOCATED", "BACKORDERED", "REJECTED")

  def input(recordedInput: String): Order = decode[Order](recordedInput).toTry.get

  def replay(order: Order, calls: RecordedCalls): String =
    def recorded[A: Encoder, B: Decoder](service: String, operation: String)(request: A): B =
      decode[B](calls.answer(service, operation, request.asJson.noSpaces)).toTry.get

    AllocateOrderHandler(
      inventory = recorded("inventory", "lookup")(_),
      quota = recorded("quota", "reserve")(_),
      pricing = recorded("pricing", "quote")(_),
      fraud = recorded("fraud", "screen")(_)
    ).handle(order).asJson.noSpaces

  override def rules: java.util.List[Rule] = AllocateOrderRules.all
```

its rules, in a file of their own next to it:

```scala
package com.example.allocation

import replay.adapter.Rule

object AllocateOrderRules:

  val all: java.util.List[Rule] = java.util.List.of(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per call"),
    Rule.expected("state:/lines/*/warehouse").approved("v2 renames warehouse to warehouseId"),
    Rule.expected("state:/lines/*/warehouseId").approved("v2 renames warehouse to warehouseId"),
    Rule.expected("state:/lines/*/total").proposed("v2 rounds half-even, waiting for finance")
  )
```

and one line of registration in `src/main/resources/META-INF/services/replay.adapter.ReplayAdapter`:

```
com.example.allocation.AllocateOrderReplay
```

Four members are required. `rules` is optional and used here. `taskTypes` (the task type `allocate-order`) and
`coverage` (`com.example.allocation.*` without this class) are defaulted and not written. The image's second handler,
`release-order`, lives in the package `com.example.release` with an adapter of its own, so each handler's default
coverage scope is its own code.

## What the tool does with an adapter

**Per run**, in this order; the first that applies decides the verdict.

| What happens | Verdict | Reason | Detail |
|---|---|---|---|
| the run's task type is not in `taskTypes()` | Couldn't replay | `out of scope` | `task type` |
| the run's recorded state is not in `states()` | Couldn't replay | `out of scope` | `state` |
| `input(..)` throws | Couldn't replay | `bad input` | `input` |
| the run exceeds its time limit | Couldn't replay | `timeout` | `REPLAY_RUN_TIME_LIMIT` |
| `replay(..)` returns text that is not JSON | Couldn't replay | `unit failed` | `output` |
| `answer` gets a service or operation that is not shaped like a name | Couldn't replay | `unit failed` | `call name` |
| the adapter cannot be made | Couldn't replay | `unit failed` | `adapter` |
| `answer` finds no recorded call left | Mismatch | `unrecorded call` | `<service>.<operation>` |
| `replay(..)` throws anything else | Mismatch | `new-path error` | the exception's class name |
| a difference no approved rule explains | Mismatch | `difference` | the paths |
| every difference is accepted by an approved `expected` rule | Expected mismatch | `approved rules` | the rule patterns |
| no difference left | Match | | |

**Sharing between runs.** Runs are replayed in parallel lanes. The tool makes one adapter instance per lane
(`adapterClass.getConstructor().newInstance()`), and a new one after a timeout; the timed-out thread and its adapter are
abandoned. An instance replays one run at a time, so its fields need no synchronisation. Anything static, such as a
Scala `object` or a cache, is shared by all lanes and must be immutable or thread-safe. `replay` must be a function of
its arguments: state carried from one run to the next would make the same hour give different verdicts with a
different number of lanes. A `RecordedCalls` belongs to one run, may be called from any thread the handler starts for
that run, and refuses calls with `IllegalStateException` once the run has ended or timed out.

`handler()`, `states()`, `taskTypes()`, `coverage()` and `rules()` are read once, from an instance that never replays a
run. They must return constants.

**Class loading.** The replay JVM supplies `replay.adapter.*` itself and loads the image's jars in their own class
loader, which sees those classes and the JDK and nothing else of the tool. So a handler repository depends on the jar
as `provided`, a copy bundled in the image is ignored, and the handler's own libraries (its Scala version, its JSON
library) cannot clash with the tool's. Lane threads have the image's loader as their context class loader.

**Call matching.** For `answer(service, operation, request)` the candidates are this run's recorded calls to the same
service and operation that have not been answered yet. The first whose request equals the new request, after approved
`ignore` and `mask` rules, answers. If none is equal, the one whose request differs in the fewest places answers (the
earliest recorded on a tie), and those differences are reported. A service called several times in a run is therefore
matched by what was asked, not by the order of asking. If no candidate is left the run is an `unrecorded call`: the
tool records that first, then throws an unchecked exception from this call and from every later call of the run, so a
handler that catches the exception and falls back cannot produce a Match. A recorded call the new code never asked for
is a `missing` difference at `call:<service>.<operation>`.

**Paths.** Every difference is named by a path, never by a value.

| Path | Where |
|---|---|
| `state:/<segments>` | in the output |
| `call:<service>.<operation>:request/<segments>` | in the request of a call |
| `call:<service>.<operation>` | a recorded call the new code no longer makes |

Before a path is stored or shown it is generalised: every segment that is not shaped like a name
(`[A-Za-z_][A-Za-z0-9_-]{0,63}`) becomes `*`. List indexes, ids and data used as map keys all become `*`, so the same
difference in many runs is one group, and a path cannot carry a recorded value. A difference has a kind: `missing`
(recorded only), `added` (new only), `changed` (the value differs) or `type` (the JSON type differs).

**Rules.** A rule is a kind on a path pattern. A pattern has the three forms of a path; a segment is a name, `*`
(exactly one segment) or `**` (any number, also none), and a service or operation is a name or `*`. Because paths are
generalised, a pattern cannot name a list index: write `state:/lines/*/total`.

| Kind | Effect |
|---|---|
| `ignore` | drops every difference at or under the path, also when matching calls |
| `presence` | drops `changed` and `type`: the field must be there, its value is not compared |
| `mask` | drops `changed`, also when matching calls; keeps `type`, `missing` and `added` |
| `expected` | accepts the differences at the path; a run whose differences are all accepted is an Expected mismatch |

A rule is `approved` or `proposed`. A proposed rule changes no verdict; the report counts the runs it would apply to,
which shows what approving it would do. The report lists every rule with the number of runs it applied in, including
rules no run hit.

**Coverage.** `coverage()` says which classes are the code under test, as class-name patterns for the JaCoCo agent. An
entry may hold letters, digits and `_ . $ * ?` only, and a scope includes at least one pattern; both are checked when
the scope is made. Whatever the scope, the tool leaves out the adapter class with everything nested in it, the image's
test jars and classes named `*Spec` or `*Test`.

**Image build.** The tool's `image-build` step runs in the handler's CI. It loads the registered adapters with
`java.util.ServiceLoader`, reads what they say about themselves, and writes each handler's name and adapter class and
the contract version into the first layer of the image. The pages list handlers from that manifest and never run image
code. The build fails, naming the class, when no adapter is registered, an adapter has no public no-argument
constructor (a Scala `object` has none), two adapters share a handler name, a rule pattern is invalid, a coverage scope
is invalid or empty, or a scope matches no class.

**Versioning.** The contract only ever gains default methods and static factories, and `AdapterApi.VERSION` goes up by
one when it does. An image records the version it was built against. An image built against a newer version than the
tool has is refused when a replay is started (`400`), and again by the replay JVM.

**Data safety.** Nothing an adapter returns or throws while replaying reaches a log, the database or the report except
the paths at which the output differs, the names passed to `answer`, and the class name of a thrown exception.
Exception messages, causes and stack traces are never read. What the handler prints is discarded.

## Why it is shaped this way

The requirement (section 5) asks for eight outcomes. Each one decided a part of the shape.

1. **Onboarding is small.** One class with four required members and one registration line. The sample adapter is 14
   lines of code after its imports, and its rules are one line each. Nothing is generated and no build plugin is needed.
2. **The tool can replay a run.** `input` and `replay` are the two steps of a replay. They are separate methods so that
   the tool knows which step failed: a throw from `input` is `bad input`, a replay error; a throw from `replay` is a
   `new-path error`, a Mismatch. Nobody has to remember to throw a special exception for malformed input.
3. **Calls are answered from the recording.** `RecordedCalls.answer` is the only thing a stub client calls. The handler
   gets ordinary client objects through its constructor and does not know it is being replayed. A new `RecordedCalls`
   per run, closed by the tool when the run ends, means a thread left over from a timed-out run cannot take the next
   run's answers.
4. **Differences are explained.** Paths and rule patterns are plain strings with one grammar, checked when a `Rule` is
   made, so a typo stops the image build and not a replay. The two-step factory (`Rule.expected(..).approved(why)`)
   makes it impossible to write a rule that does not say whether it is approved, and why.
5. **Out of scope runs are recognised.** `states()` is abstract, so the compiler requires it. `taskTypes()` has an
   honest default, the handler's own name.
6. **Coverage scope.** The adapter sits next to the handler, so its package is the code under test and the default is
   right for most handlers. The image build fails when a scope matches no class, which catches an adapter placed in a
   package of its own.
7. **One version for many handlers.** One adapter class per handler, each registered on its own line. The image build
   writes the list into the manifest.
8. **Thread safety is explicit.** One sentence covers it: instance fields are yours, anything static is shared. One
   instance per lane is the isolation the requirement asks for, and it needs no second type.

Java, not Scala, because a handler in any Scala version, in Java or in Kotlin can implement a Java interface, and the
replay JVM then shares nothing with the handler but this jar. `RecordedCalls` is a functional interface so that an
adapter is unit-tested by passing a lambda.

## Considered and rejected

- **A shared adapter plus `newLane(recording)` and a `Lane` type.** It adds a second type to implement, and it needs a
  lane-bound recording that the tool re-points per run and must revoke after a timeout. One instance per lane and one
  `RecordedCalls` per run give the same isolation with less to learn.
- **`throw new BadInput(field)`.** A team that forgets it turns malformed runs into Mismatches and skews the error
  share. Separate `input` and `replay` methods classify automatically. The cost is that the detail is the fixed word
  `input`.
- **Declared typed operations (`Recording.operation(...)`, `Operation`, `FromJson`, `ToJson`).** Five more types and a
  declaration per operation, where `answer` and three lines of the team's own codec do the same job. The leak it
  closes, a recorded value used as a call name, is closed by checking the shape of call names.
- **Match keys (`keyedBy`).** Matching the equal request first already handles a service called several times. A wrong
  key makes every run an `unrecorded call`.
- **Recorded failures (`failingWith`, `RecordedFailure`).** The export's `calls` column has no failure field. The
  sample handler models failures as values in the response.
- **A recorded clock (`Recording.clock()`).** It helps only handlers that take a `Clock`, and the sample does not.
- **A public abort type that is an `Error`.** The verdict is recorded before the throw, so the exception type does not
  matter and adapters never need to name it.
- **A close hook.** No handler owns a resource yet.
- **A versioned package `replay.adapter.v1` with bridges.** It carries old majors forever for a break that may never
  come. Additive-only evolution and a version in the manifest are enough.
- **A two-step `RunScope.taskTypes(...).states(...)` and a `Rules.of` wrapper.** `states()` is abstract, so the
  compiler already requires it, and `List.of` needs no wrapper type.
- **A required `coverage()`.** The adapter's package is the code under test, and the image build catches the adapter
  that sits elsewhere.
- **The adapter in the test source set.** It hides the adapter from "next to the handler" and makes registration
  depend on the test jar. The tool leaves the adapter class out of coverage instead.
- **Rules approved by default, with `.proposed()` as a modifier.** A rule should not change verdicts unless its author
  wrote "approved".
- **Compiling the contract for Java 11.** No handler on a JDK older than 17 is known, and records keep `Rule` and
  `CoverageScope` small.
- **Deriving client stubs with `java.lang.reflect.Proxy` or macros.** They guess service names, request shapes and
  codecs from erased signatures, so a mistake becomes a mismatch in a report and not a compile error.
- **A Scala DSL or a circe helper module.** It would tie every handler repository to one Scala version and one JSON
  library, and it would be a second library shared with the handler.
- **Rules in a file outside the image.** The report shows "every rule of the adapter", and a rule should be reviewed
  and pinned with the code it excuses.
- **A build setting that lists adapter classes.** It moves registration away from the handler. `ServiceLoader` is
  standard and sits beside the code.
- **A thread-local recording.** It breaks as soon as the handler uses its own threads.

## Known limits

- One stub line per client operation. They are written by hand, not derived.
- A rule change needs a new image, because rules are code.
- Clocks, random values and generated ids are handled only by `ignore` or `mask` rules.
- A handler with no constructor seam for its clients cannot be adapted without changing it.
- Service and operation names are strings. A typo makes every run an `unrecorded call`.
- Generalising looks at the shape of a path segment. A recorded value that is used as a map key or a call name and
  happens to look like an identifier, such as a SKU `ABC-123`, passes as a name and would be shown.
- `bad input` does not name the field that was malformed.
- The adapter and the handler see raw recorded JSON. The replay JVM discards what they print, but an adapter that
  writes to a file or a socket of its own is not stopped.
- JSON crosses the boundary as text, so a run pays one parse and one print per input, call and output.

## Add a handler

1. **Depend on the contract**, as `provided`: the replay JVM supplies it.

   ```scala
   libraryDependencies += "io.replay" % "replay-adapter-api" % "1.0.0" % Provided
   ```

2. **Write the adapter class** next to the handler: a public class with a public no-argument constructor that
   implements `ReplayAdapter`. Give it `handler`, `states`, `input` and `replay`. In `replay`, build the handler with
   clients whose every operation is one call to `calls.answer(service, operation, requestJson)`, using the service and
   operation names production recorded. Override `taskTypes` only when the recorded task type is not the handler's
   name, and `coverage` only when the code under test is not the adapter's package.

3. **Register it**: add the class name as one line to
   `src/main/resources/META-INF/services/replay.adapter.ReplayAdapter`. One image can hold several handlers, one line
   each.

4. **Start with no rules.** Replay, read the Not a Match tab, and add a rule for each difference that is known and
   agreed: `proposed` first, to see in the Rules tab how many runs it would explain, then `approved`.

5. **Build the image in CI.** After the build has made the jars, run the tool's `image-build` command from the
   repository root. It checks the adapters (see "Image build" above), builds the image and pushes it under the commit
   and under `PR-<n>`, with plain registry HTTP and no Docker daemon.

   ```
   java -cp <image-build class path> replay.imagebuild.Main \
     --commit "$(git rev-parse HEAD)" \
     --built-at "$(git show -s --format=%cI HEAD)" \
     --class-path "$RUNTIME_CLASS_PATH" \
     --test-jar target/orders-tests.jar \
     --source-root src/main/scala \
     --registry https://registry.example.com \
     --repository replay/orders \
     --pull-request "$PR_NUMBER"
   ```

   | Option | |
   |---|---|
   | `--commit` | the 40 hex characters of the commit; always pushed as a tag |
   | `--class-path` | the handler's jars in loading order, separated like any Java class path. Jars only, each with a file name of its own |
   | `--test-jar` | a jar the image holds but no replay loads or measures; may be repeated. It may also be on `--class-path` |
   | `--source-root` | a folder of sources, relative to the working directory; may be repeated. The Coverage tab shows a file from the first root that has it |
   | `--registry`, `--repository` | where to push |
   | `--pull-request` | optional; also pushes `PR-<n>`, which the New replay page lists |
   | `--built-at` | optional; the time the image says it was built at. Default: now |

   - **The contract jar.** Put `replay-adapter-api` on `--class-path` if the build has it at hand: the image then
     records the version the handler was compiled against. Without it, the image records the version of the
     `image-build` in use. Either way the jar itself is left out of the image.
   - **The same build gives the same image.** Layers are written without times or owners, so the sources and jars
     layers of an unchanged build have the same digest every time. The first layer holds the build time: pass the
     commit's time as `--built-at`, as above, and a re-run of the same commit pushes the same image digest; leave it
     out and each run pushes a new image under the same commit tag, which replays already started do not follow,
     because a replay stores the digest it resolved.
   - **Exit status.** `0` pushed; the tags and the image digest are printed. `1` not pushed: one line per thing to fix
     on standard error, an adapter's fault as its fixed words and the class, such as
     `no public no-argument constructor: com.example.orders.OrdersReplay`. `64` the command line is wrong.

   The image is an OCI image (`application/vnd.oci.image.manifest.v1+json`) with a config
   (`application/vnd.oci.image.config.v1+json`) and three `application/vnd.oci.image.layer.v1.tar+gzip` layers:
   `manifest.json`, `sources/<source root>/…`, `jars/<file name>`.

6. **Unit-test the adapter** in the handler repository. `RecordedCalls` has one method, so a lambda stands in for the
   recording and no test kit is needed:

   ```scala
   test("an order with stock, quota and a price is allocated"):
     val order = adapter.input(recordedInput)

     val output = adapter.replay(order, (service, operation, _) => recordedAnswers(s"$service.$operation"))

     assertEquals(output, recordedOutput)
   ```

   `recordedInput`, `recordedAnswers` (a `Map` from `"inventory.lookup"` and the like to the answer) and
   `recordedOutput` are JSON text copied from one recorded run; see `AllocateOrderReplaySpec` in the sample handler.

7. **Replay.** Open New replay, pick the `PR-<n>` image and the handler, pick the hours.
