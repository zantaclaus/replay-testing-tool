# Adapter contract (judged)

## Interface
```java
// ===== module adapter-api, package replay.adapter. Plain Java 17, no dependencies. =====
// Four public types. A handler team implements one (ReplayAdapter), calls one (RecordedCalls)
// and builds Rule values. CoverageScope is touched only to override the default.
// Handler repositories depend on the jar as `provided`: the replay JVM supplies these classes
// itself, parent-first, so a copy bundled in an image is ignored.

// ---------------------------------------------------------------- ReplayAdapter.java
package replay.adapter;

import java.util.List;
import java.util.Set;

/**
 * Connects one handler to the Replay Tool.
 *
 * One public class with a public no-argument constructor per handler, listed in
 * META-INF/services/replay.adapter.ReplayAdapter.
 *
 * Sharing: the tool creates one instance per lane, and a new one after a timeout. An instance
 * replays one run at a time, so instance fields need no synchronisation. Anything static
 * (a Scala object, a companion, a cache) is shared by all lanes and must be immutable or thread-safe.
 *
 * handler(), states(), taskTypes(), coverage() and rules() are read once, from an instance that
 * never replays a run. They must return constants.
 *
 * @param <I> the handler's own input type
 */
public interface ReplayAdapter<I> {

  /** The handler's name as the pages show it, e.g. "allocate-order". Unique within an image. */
  String handler();

  /** The recorded final states this handler knows. A run in any other state is out of scope. */
  Set<String> states();

  /**
   * Decodes the recorded input with the handler's own codec.
   * Anything thrown here makes the run `bad input`.
   */
  I input(String recordedInput) throws Exception;

  /**
   * Runs the handler on one input and returns its output as JSON, ready to compare with the
   * recorded output. The handler's service clients get their answers from `calls`.
   * Anything thrown here makes the run a `new-path error`, named by the exception's class.
   * All of the run's work must be finished when this returns; block on anything asynchronous.
   */
  String replay(I input, RecordedCalls calls) throws Exception;

  /** The recorded task types that belong to this handler. A run of any other type is out of scope. */
  default Set<String> taskTypes() { return Set.of(handler()); }

  /**
   * The code under test. Default: the adapter's own package and its sub-packages.
   * The tool always leaves out the adapter class, everything nested in it, the image's test jar
   * and classes named *Spec or *Test.
   */
  default CoverageScope coverage() { return CoverageScope.packageOf(getClass()); }

  /** Known differences. A new handler starts with none. */
  default List<Rule> rules() { return List.of(); }
}

// ---------------------------------------------------------------- RecordedCalls.java
package replay.adapter;

/**
 * The calls production made in one run. The tool creates one per run and closes it when the run
 * ends or times out. Safe to call from any thread the handler starts for that run.
 */
@FunctionalInterface
public interface RecordedCalls {

  /**
   * The JSON answer production got for the matching call of this run.
   *
   * Matching: among this run's recorded calls to the same service and operation that have not
   * been answered yet, the first whose request equals `request` after approved ignore and mask
   * rules; otherwise the first not yet answered, in recorded order, and the request differences
   * are reported at call:<service>.<operation>:request/<path>.
   *
   * When none is left, the run is an `unrecorded call` named <service>.<operation>. The tool
   * records that first and then throws an unchecked exception, from this call and from every
   * later call of the run, so the verdict holds whatever the handler does with the exception.
   * Adapters never catch it.
   *
   * After the run has ended or timed out, this throws IllegalStateException and changes nothing.
   *
   * @param service   the other service, as recorded, e.g. "quota". A constant: [A-Za-z][A-Za-z0-9_-]*
   * @param operation the operation on it, as recorded, e.g. "reserve". A constant of the same form
   * @param request   the request as JSON, in the shape production recorded it
   */
  String answer(String service, String operation, String request);
}

// ---------------------------------------------------------------- Rule.java
package replay.adapter;

import java.util.regex.Pattern;

/**
 * A statement about a known difference, on a path pattern:
 *
 *   state:/<segments>                                 the output
 *   call:<service>.<operation>:request/<segments>     a request
 *   call:<service>.<operation>                        a recorded call the new code no longer makes
 *
 * A segment is a name, `*` (one segment) or `**` (any number of segments).
 * <service> and <operation> are a name or `*`.
 */
public record Rule(Kind kind, String pattern, boolean approved, String why) {

  public enum Kind { IGNORE, PRESENCE, MASK, EXPECTED }

  private static final String NAME = "[A-Za-z][A-Za-z0-9_-]*";
  private static final String SEGMENTS = "(/[^/]+)+";
  private static final Pattern PATTERN = Pattern.compile(
      "state:" + SEGMENTS
          + "|call:(" + NAME + "|\\*)\\.(" + NAME + "|\\*)(:request" + SEGMENTS + ")?");

  public Rule {
    if (!PATTERN.matcher(pattern).matches()) {
      throw new IllegalArgumentException("not a rule pattern: " + pattern);
    }
    if (why.isBlank()) {
      throw new IllegalArgumentException("rule " + pattern + " needs a reason");
    }
  }

  /** Drops every difference at or under the path, also when matching calls. */
  public static Draft ignore(String pattern) { return new Draft(Kind.IGNORE, pattern); }

  /** Compares presence only: a value or its type may change, it may not appear or disappear. */
  public static Draft presence(String pattern) { return new Draft(Kind.PRESENCE, pattern); }

  /**
   * Hides the value: a changed value is no difference, also when matching calls.
   * A changed type, a missing or an added field still is.
   */
  public static Draft mask(String pattern) { return new Draft(Kind.MASK, pattern); }

  /** Accepts the differences at the path. A run whose differences are all accepted is an Expected mismatch. */
  public static Draft expected(String pattern) { return new Draft(Kind.EXPECTED, pattern); }

  /** A rule is not a rule until it says whether it is approved, and why. */
  public record Draft(Kind kind, String pattern) {

    /** Changes verdicts. */
    public Rule approved(String why) { return new Rule(kind, pattern, true, why); }

    /** Counted in the report, changes no verdict. */
    public Rule proposed(String why) { return new Rule(kind, pattern, false, why); }
  }
}

// ---------------------------------------------------------------- CoverageScope.java
package replay.adapter;

import java.util.List;
import java.util.stream.Stream;

/** The code under test, as class-name patterns in JaCoCo form, e.g. "com.example.allocation.*". */
public record CoverageScope(List<String> includes, List<String> excludes) {

  public CoverageScope {
    includes = List.copyOf(includes);
    excludes = List.copyOf(excludes);
  }

  /** The package of `type` and its sub-packages. */
  public static CoverageScope packageOf(Class<?> type) { return packages(type.getPackageName()); }

  /** The named packages and their sub-packages. */
  public static CoverageScope packages(String... names) {
    return new CoverageScope(Stream.of(names).map(name -> name + ".*").toList(), List.of());
  }

  /** Also these classes, by full name. */
  public CoverageScope withClasses(String... classNames) {
    return new CoverageScope(concat(includes, classNames), excludes);
  }

  /** Without the classes these patterns match. */
  public CoverageScope excluding(String... patterns) {
    return new CoverageScope(includes, concat(excludes, patterns));
  }

  private static List<String> concat(List<String> existing, String... added) {
    return Stream.concat(existing.stream(), Stream.of(added)).toList();
  }
}

// ---------------------------------------------------------------- registration
// src/main/resources/META-INF/services/replay.adapter.ReplayAdapter
//   com.example.allocation.AllocateOrderReplay

// ---------------------------------------------------------------- what the tool does with it (contract, not public API)
//
// Image build   A tool-provided step, run in the handler's CI, runs the engine in `describe` mode over
//               the class path. It loads the registered adapters with java.util.ServiceLoader and writes
//               each handler's name and adapter class, and the adapter-api version, into layer 1 of the
//               image. The pages list handlers from that manifest and never run image code.
//               The build fails, naming the class, when: no adapter is registered, an adapter has no
//               public no-argument constructor (a Scala `object` has none), two adapters share a handler
//               name, a rule pattern does not parse, or the coverage scope matches no class outside the
//               adapter and the test jar.
//
// Sharing       per lane:  adapter = adapterClass.getConstructor().newInstance()
//               per run:   a new RecordedCalls, closed when the run ends or times out
//               timeout:   the lane gets a new thread and a new adapter; the old ones are abandoned
//
// Verdicts      task type not in taskTypes()        -> Couldn't replay / out of scope   (task type)
//               state not in states()               -> Couldn't replay / out of scope   (state)
//               input(..) throws                    -> Couldn't replay / bad input      (input)
//               answer finds no recorded call       -> Mismatch / unrecorded call       (service.operation),
//                                                      whether or not the handler swallowed the exception
//               replay(..) throws anything else     -> Mismatch / new-path error        (exception class)
//               replay(..) returns text, not JSON   -> Couldn't replay / unit failed    (output)
//               answer gets a malformed call name   -> Couldn't replay / unit failed    (call name)
//               recorded call never asked for       -> difference `missing` at call:<service>.<operation>
//               over the time limit                 -> Couldn't replay / timeout        (the setting)
//
// Data safety   Nothing an adapter returns or throws at run time reaches a log, the database or the
//               report except the output's difference paths, a validated call name and an exception's
//               class name. Exception messages, causes and stack traces are never read.
//
// Versioning    adapter-api only ever gains default methods and static factories. The manifest records
//               the version the image was compiled against; an image compiled against a newer version
//               than the tool's fails the hour with a fixed word and is not retried.
```

## Sample adapter
```scala
// File 1 of 2: sample-handler/src/main/scala/com/example/allocation/AllocateOrderReplay.scala
//
// Assumed handler shape (the handler's own code, unchanged by replay):
//   trait InventoryClient { def lookup(request: StockRequest): Stock }            // once per line
//   trait QuotaClient     { def reserve(request: QuotaRequest): QuotaDecision }   // once per order
//   trait PricingClient   { def quote(request: QuoteRequest): Quote }             // once per order
//   final class AllocateOrderHandler(inventory: InventoryClient, quota: QuotaClient, pricing: PricingClient):
//     def handle(order: Order): Allocation
//   object AllocationCodecs   // the handler's own circe codecs, as givens

package com.example.allocation

import com.example.allocation.AllocationCodecs.given
import io.circe.{Decoder, Encoder}
import io.circe.parser.decode
import io.circe.syntax.*
import replay.adapter.{RecordedCalls, ReplayAdapter, Rule}

final class AllocateOrderReplay extends ReplayAdapter[Order]:

  def handler: String = "allocate-order"

  def states: java.util.Set[String] = java.util.Set.of("ALLOCATED", "PARTIALLY_ALLOCATED", "REJECTED")

  def input(recorded: String): Order = decode[Order](recorded).toTry.get

  def replay(order: Order, calls: RecordedCalls): String =
    def recorded[A: Encoder, B: Decoder](service: String, operation: String)(request: A): B =
      decode[B](calls.answer(service, operation, request.asJson.noSpaces)).toTry.get

    AllocateOrderHandler(
      inventory = request => recorded("inventory", "lookup")(request),
      quota     = request => recorded("quota", "reserve")(request),
      pricing   = request => recorded("pricing", "quote")(request)
    ).handle(order).asJson.noSpaces

  override def rules: java.util.List[Rule] = java.util.List.of(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per run"),
    Rule.expected("state:/summary/total").proposed("v2 rounds half-even, waiting for finance")
  )

// File 2 of 2: sample-handler/src/main/resources/META-INF/services/replay.adapter.ReplayAdapter
//
//   com.example.allocation.AllocateOrderReplay

// Size: 17 lines of code after the imports, plus one line of registration.
// Required members: handler, states, input, replay. Optional and used here: rules.
// Defaulted and not written: taskTypes (= "allocate-order") and coverage (= com.example.allocation.*
// minus this class).
//
// The adapter is unit-tested in the handler repository with no test kit, because RecordedCalls is a
// single-method interface:
//   val output = AllocateOrderReplay().replay(order, (service, operation, _) => fixtures(s"$service.$operation"))
//
// Not compiled: the task forbade writing files. Check the three `request => recorded(...)(request)`
// lambdas first. They rely on Scala 3 turning a lambda into a single-method client trait and
// inferring A from the trait's parameter and B from its result. If inference fails, write
// `recorded[StockRequest, Stock]("inventory", "lookup")(request)`.
```

## Decisions
**Verification status.** Neither the Java interface nor the Scala sample was compiled, because the task forbade writing files. Compile both before `docs/adapter.md` quotes them; the lambda inference in the sample is the line most at risk.

**Base: proposal 1 (one class per handler, one instance per lane).** It wins on sample size, on speculative abstraction and, less obviously, on thread safety.

- **Size.** The sample is 17 lines plus one registration line, with four required members. Proposals 2 and 3 are about 45 lines each and add 3 and 8 more public types.
- **Thread safety.** One sentence covers it: instance fields are yours, anything static is shared. The tool creates one adapter per lane, which is outcome 8 as written.
- **A per-run `RecordedCalls` is the safer shape.** Proposals 2 and 3 hand a lane-bound recording in once and re-point it before each run. A thread left over from a timed-out run can then take the next run's answers unless the tool also revokes it. With one object per run that cannot happen: the tool closes the finished run's object.
- **Bad input cannot be misclassified.** `input` and `replay` are separate methods, so the tool classifies by which one threw. Nobody has to remember `throw new BadInput(field)`.

**Grafted from proposal 2**

- **Image-build checks.** `describe` fails in the handler's CI, naming the class, for: no adapter, no public no-argument constructor, duplicate handler name, bad rule pattern, or a coverage scope that matches no class. The last check guards the defaulted scope: an adapter put in a `replay` sub-package measures only itself, which is excluded, so the build fails.
- **Rule patterns are checked in the factory**, so a typo stops the image build, not a replay.
- **`RecordedCalls` is a `@FunctionalInterface`**, so an adapter is unit-tested with a lambda and no test kit.
- **Evolution rule.** The API only gains default methods and static factories. The manifest records the API version, and a newer image fails the hour with a fixed word.

**Grafted from proposal 3**

- **The unrecorded-call mark is sticky and total.** The tool records it before throwing, and every later `answer` of that run throws too. A handler's `recover` cannot produce a Match from a fallback.
- **Stale threads are refused.** `answer` throws `IllegalStateException` once the run has ended or timed out.
- **A third rule pattern, `call:<service>.<operation>`,** for a recorded call the new code no longer makes. Without it that `missing` difference could never be ruled expected.
- **Call names are checked.** `answer` accepts only `[A-Za-z][A-Za-z0-9_-]*` for service and operation; anything else is `unit failed` (`call name`). This stops `answer("inventory", email, …)` from putting a recorded value into a reason. It narrows the gap but does not close it: a value shaped like an identifier, such as a SKU, still passes.
- **`provided` dependency, parent-first loading,** so a bundled copy of the API cannot clash.

**Additions of mine**

- **`CoverageScope.withClasses`.** Outcome 6 says "packages and classes", and proposal 1 could only add classes through raw patterns.
- **`Rule` rejects a blank reason.**

**Changes this forces in `docs/architecture.md`**

- **Section 4:** replace the interface. `Lane`, `newLane()`, `Scope` and `BadInput` go; `ReplayAdapter<I>` gains `states`, `taskTypes`, `input` and `replay`.
- **Section 5:**
  - The `bad input` detail becomes the fixed word `input`.
  - `unit failed` gains the fixed words `output` and `call name`.
  - A recorded call never asked for is a `missing` difference at `call:<service>.<operation>`.
- **Section 6:** after a timeout the lane gets a new adapter instance, not a new `Lane`.
- **Section 9:** the manifest's handler list is written by the image build's `describe` step.

**Known limits, to state in `docs/adapter.md`**

- One stub line per client operation; they are not derived.
- A rule change needs a new image, so end-to-end test 2 rebuilds and pushes.
- Clock, random values and generated ids are handled only by `ignore` or `mask` rules.
- A handler with no constructor seam for its clients cannot be adapted without changing it.
- Service and operation names are strings; a typo makes every run an `unrecorded call`.
- The adapter and handler see raw recorded JSON, so the engine must discard their stdout and stderr (architecture section 6 already does).
- Path segments that are map keys taken from recorded values can still carry a value; the comparison must generalise them.
- JSON crosses the boundary as strings; measure that cost against the 50,000-runs-in-2-minutes target.

## Rejected
Considered and rejected (for `docs/adapter.md`):

- **A shared adapter plus `newLane(recording)` and a `Lane` type** (the brief, proposals 2 and 3). It adds a second type to implement, and it needs a lane-bound recording that the tool re-points per run and must revoke after a timeout. One instance per lane and one `RecordedCalls` per run give the same isolation with less to learn.
- **`throw new BadInput(field)`** (the brief, proposal 3). A team that forgets it turns malformed runs into Mismatches and skews the error share. Separate `input` and `replay` methods classify automatically. The cost is that the detail is the fixed word `input`; field naming can be added later as an optional exception.
- **Declared typed operations: `Recording.operation(...)`, `Operation`, `FromJson`, `ToJson`** (proposal 3). Five more types and a declaration per operation, where `answer` plus three lines of the team's own codec do the same job. The leak it closes is narrowed by checking call names.
- **`keyedBy` match keys** (proposal 3). Equal-request-first matching already handles a service called several times. A wrong key makes every run an `unrecorded call`. No handler needs it yet, and it can be added as an optional method.
- **`failingWith` and `RecordedFailure`** (proposal 3). The export's `calls` column has no failure field. The sample models failures as values in the response.
- **`Recording.clock()`** (proposal 3). It helps only handlers that take a `Clock`, and the sample does not.
- **A public abort type that is an `Error`** (proposal 3). The verdict is recorded before the throw, so the exception type does not matter and adapters never need to name it.
- **A close hook (`Lane.closing`)** (proposal 3). No handler owns a resource yet. Support for `AutoCloseable` adapters can be added without breaking anyone.
- **A versioned package `replay.adapter.v1` with bridges** (proposal 3). It carries old majors forever for a break that may never come. Additive-only evolution and a version in the manifest are enough.
- **A two-step `RunScope.taskTypes(...).states(...)`, `Rules.of`** (proposals 2 and 3). `states()` is abstract, so it is already required by the compiler; `taskTypes()` has an honest default. `List.of` needs no wrapper type.
- **A required `coverage()`** (proposals 2 and 3). The adapter sits next to the handler, so its package is the code under test. The image build fails when the scope matches no class, which catches the misplaced adapter.
- **The adapter in the test source set** (proposal 2). It hides the adapter from "next to the handler" and makes registration depend on the test jar. The tool excludes the adapter class instead.
- **Rules approved by default, with `.proposed()` as a modifier** (proposal 2). A rule should not change verdicts unless its author wrote "approved".
- **Compiling the API with `--release 11`** (proposals 2 and 3). The brief sets Java 17 and no handler on an older JDK is known. Records keep `Rule` and `CoverageScope` small.
- **Deriving client stubs with `java.lang.reflect.Proxy` or macros.** They guess service names, request shapes and codecs from erased signatures, so a mistake becomes a runtime mismatch in a report, not a compile error.
- **A Scala DSL or circe helper module.** It would tie every handler repository to one Scala version and one JSON library, and it would be a second library shared with the handler.
- **Rules in a file outside the image.** The requirement speaks of "every rule of the adapter", and a rule should be reviewed and pinned with the code it excuses.
- **A build setting that lists adapter classes.** It moves registration away from the handler; `ServiceLoader` is standard and sits beside the code.
- **A thread-local recording.** It breaks as soon as the handler uses its own threads.
