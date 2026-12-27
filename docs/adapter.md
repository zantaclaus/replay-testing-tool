# The adapter: how a handler is connected to the Replay Tool

An adapter is one small class that sits next to a handler and tells the tool four things: what the handler is called,
which recorded runs are its own, how to turn a recorded input into the handler's input, and how to run the handler
with its calls answered from the recording. Everything else has a default.

There are two ways to write one.

- **In Scala, with the kit.** The jar `io.replay:replay-kit` (package `replay.kit`, Scala 2.13) derives a fake client
  from each client trait of the handler, runs a handler that returns a `Future`, and carries a recording for unit
  tests. The adapter is then a description, a list of codecs and one method. Start at [The Scala kit](#the-scala-kit).
- **Against the contract.** The jar `io.replay:replay-adapter-api` (package `replay.adapter`) is plain Java 17 with
  no dependencies. A handler in Scala 3, Java or Kotlin, or one the kit cannot serve, implements its interface
  directly. The kit is built on the same interface and adds nothing the tool knows of. The reference is
  [The interface](#the-interface) and the Javadoc of that jar.

This document explains both, the design and its reasons, and ends with the guide [Add a handler](#add-a-handler).

## The Scala kit

### What to add to the build

The kit goes into the image with the handler. The contract does not: the replay JVM supplies it.

sbt:

```scala
libraryDependencies ++= Seq(
  "io.replay" %% "replay-kit" % "1.0.0",
  "io.replay" % "replay-adapter-api" % "1.0.0" % Provided
)
```

Gradle. These lines are not exercised by this repository's tests: the build here is sbt, and no Gradle build of a
handler has been run against the kit.

```groovy
dependencies {
  implementation 'io.replay:replay-kit_2.13:1.0.0'
  compileOnly 'io.replay:replay-adapter-api:1.0.0'
  testImplementation 'io.replay:replay-adapter-api:1.0.0'
}
```

- The kit's own dependencies are the Scala library and, as `provided`, the contract. It brings no JSON library: the
  adapter hands it the handler's own (see [The codec](#the-codec)).
- The kit is built for Scala 2.13 only, with Scala 2.13.18. A handler build on an older 2.13 gets that Scala library
  through the kit. sbt 1.10 and later refuse a Scala library newer than `scalaVersion`: raise `scalaVersion` to
  2.13.18 or set `allowUnsafeScalaLibUpgrade := true`. There is no build for Scala 2.12 or Scala 3 yet.
- A method of a client trait with several arguments needs their names in the class file. scalac writes them; javac
  writes them only with `-parameters`.
- The tool's build publishes neither jar to a shared repository (step 1 of [Add a handler](#add-a-handler)).

### The complete adapter

The adapter of the sample handler `allocate-order` (v2). The handler takes four clients in its constructor,
`InventoryClient.lookup`, `QuotaClient.reserve`, `PricingClient.quote` and `FraudClient.screen`, each a trait with
one method that returns a `Future`, and an implicit `ExecutionContext`. It has circe codecs for its own types.

```scala
package com.example.allocation

import com.example.json.Circe
import replay.kit.{Description, HandlerReplay, JsonCodec, Recorded}

import scala.concurrent.Future

final class AllocateOrderReplay
    extends HandlerReplay[Order, OrderAllocation](AllocateOrderReplay.description, AllocateOrderReplay.codec) {

  private val inventory = fake[InventoryClient]("inventory")
  private val quota = fake[QuotaClient]("quota")
  private val pricing = fake[PricingClient]("pricing")
  private val fraud = fake[FraudClient]("fraud")

  protected def handle(order: Order, recorded: Recorded): Future[OrderAllocation] = {
    import recorded.executionContext
    new AllocateOrderHandler(recorded(inventory), recorded(quota), recorded(pricing), recorded(fraud)).handle(order)
  }
}

object AllocateOrderReplay {

  private val description = Description(
    handler = "allocate-order",
    states = Set("ALLOCATED", "PARTIALLY_ALLOCATED", "BACKORDERED", "REJECTED"),
    rules = AllocateOrderRules.all
  )

  private val codec = JsonCodec.of(
    Circe.entry[Order],
    Circe.entry[OrderAllocation],
    Circe.entry[StockQuery],
    Circe.entry[StockLevel],
    Circe.entry[QuotaRequest],
    Circe.entry[QuotaReservation],
    Circe.entry[PriceRequest],
    Circe.entry[PriceQuote],
    Circe.entry[FraudScreening],
    Circe.entry[FraudVerdict]
  )
}
```

`Circe.entry` is the one piece that ties the kit to the handler's JSON library. It is the handler's own code, a few
lines shared by the adapters of the image:

```scala
package com.example.json

import io.circe.parser.decode
import io.circe.syntax._
import io.circe.{Decoder, Encoder}
import replay.kit.JsonCodec

import scala.reflect.ClassTag

/** How a replay adapter writes and reads a class that has a circe codec: the bytes production records. */
object Circe {

  def entry[A: Encoder: Decoder: ClassTag]: JsonCodec.Entry[A] =
    JsonCodec.entry[A](_.asJson.noSpaces, decode[A](_).fold(throw _, identity))
}
```

its rules, in a file of their own next to it:

```scala
package com.example.allocation

import replay.adapter.Rule

object AllocateOrderRules {

  val all: List[Rule] = List(
    Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per call"),
    Rule.expected("state:/lines/*/warehouse").approved("v2 renames warehouse to warehouseId"),
    Rule.expected("state:/lines/*/warehouseId").approved("v2 renames warehouse to warehouseId"),
    Rule.expected("state:/lines/*/total").proposed("v2 rounds half-even, waiting for finance")
  )
}
```

and one line of registration in `src/main/resources/META-INF/services/replay.adapter.ReplayAdapter`:

```
com.example.allocation.AllocateOrderReplay
```

What each part is:

| Part | Is |
|---|---|
| `HandlerReplay[I, O]` | the adapter: `I` is the handler's input and `O` its output, each a class without type parameters. It implements every method of the contract, all of them `final` |
| `Description` | what the adapter says about its handler. `handler` and `states` are required; `rules` defaults to none, `taskTypes` to the handler's name and `coverage` to the adapter's package, as in the contract. The kit checks none of it; the image build does |
| `JsonCodec` | how the input is read, the output written, and every request and response of a fake written and read |
| `fake[T](service)` | a fake of the client trait `T`, declared once in a `val` of the adapter class |
| `handle(input, recorded)` | builds the handler for one run and runs it. `recorded(fake)` is this run's client; `recorded.executionContext` is where its `Future`s run |

Rules of the shape:

- Build the handler inside `handle`, for each run. An adapter instance replays many runs, one at a time, and must
  keep nothing from one run to the next. A `Recorded` is valid for its run only.
- Declare every fake in a `val` of the class, not inside `handle` and not in the companion. A fake that cannot be
  derived then throws from the constructor, and the image build names the adapter and the refusal
  (`adapter threw: <class> (replay.kit.NoCodec)`).
- A description and a codec may live in the companion. A list of codecs that cannot work is refused at the codec's
  first use, which is the adapter's constructor. A bad `Rule` pattern throws when the `Rule` is made: in a companion
  that reaches the image build as `adapter threw: <class> (java.lang.ExceptionInInitializerError)`, so a unit test
  that touches the rules is the place to catch it.
- Do not name a member of the adapter `handler`, `states`, `rules`, `taskTypes`, `coverage`, `input` or `replay`:
  those are the contract's methods and are final.
- The class is public with a public no-argument constructor, like every adapter.

### The codec

The kit ships no JSON library. Fakes and adapters write and read through `JsonCodec`, so the bytes are those of the
handler's own library, which are the ones production recorded.

```scala
trait JsonCodec {
  def supports(valueType: java.lang.reflect.Type): Boolean
  def write(value: Any, valueType: java.lang.reflect.Type): String
  def read(json: String, valueType: java.lang.reflect.Type): Any
}
```

- **A library that finds its codecs at compile time**, such as circe: list them with `JsonCodec.of(entries)`,
  one `JsonCodec.entry[A](write, read)` per class. Such a codec supports exactly the listed classes. `Int` and
  `java.lang.Integer` are one class. A type with type arguments, such as `List[Order]` or `Option[Order]`, is not
  supported by it, and an entry for such a class is refused.
- **A library that finds them by reflection**: implement the trait directly, with `supports` always true and the
  `Type` passed on to the library. Generic types then work wherever the class file still names them.
- A type is what the class file says. A value class reaches the codec as the type it wraps.
- `supports` is asked when a fake or an adapter is made, never in a run.
- What `read` throws on the recorded input is thrown by `input(..)` as it is, so the run is `bad input`.

### How a fake is derived

`fake[T]("inventory")` reads the trait `T` by reflection, once, and gives a client per run. Nothing is generated at
compile time.

| Of the trait | Becomes |
|---|---|
| every public abstract method, its parents' included, that no parent implements | the recorded call `<service>.<method name>` |
| one argument | the request: that argument as the codec writes it |
| several arguments | the request: one JSON object keyed by the argument names, in order |
| no argument | the request `{}` |
| an argument that is an `ExecutionContext` | left out of the request |
| the return type, or the `A` of `Future[A]` | what the recorded response is read as |
| `Unit` or `Future[Unit]` | the call is asked and its response dropped |
| a concrete method, also one that implements what another parent declares | runs its own code over the faked ones |

- A client asks the recording at once, on the calling thread, so calls reach the recording in the order the handler
  made them. A method that returns a `Future` gets one that is already complete, failed when the call failed. Any
  other method throws the failure.
- Every abstract member is a call: also `def name: String`, an abstract `val` and the `close()` of `AutoCloseable`.
- A method that two parents declare, or that narrows the return type of a parent's, is one call, read as the most
  specific return type.
- A checked exception thrown by a concrete method of the trait reaches the caller wrapped in
  `java.lang.reflect.UndeclaredThrowableException`.
- The service name is the constant passed to `fake`; the operation is the method's name. Both must be the names
  production recorded, and both must have the shape of a call name (see Paths, below).
- Compare the requests with the recording before the first replay: the request of a fake is the argument as the
  handler's codec writes it. A unit test that asserts the literal requests guards those bytes
  ([Unit-test an adapter](#unit-test-an-adapter)).

**When to write a call by hand.** A fake is derived for the whole trait or not at all. When one method cannot be
derived, write that client yourself and let each method ask `recorded.call`:

```scala
// inside handle: a client whose method returns Future[Int], which no fake can be derived for
val stock = new StockCountClient {
  def count(query: StockQuery): Future[Int] =
    Future.successful(recorded.call("inventory", "count", query.asJson.noSpaces)(_.toInt))
}
```

`recorded.call(service, operation, request)(decode)` asks the recording for one call with a request you wrote as JSON
and reads the response with `decode`. `service` and `operation` must be constants. `StockCountClient` is an example
and not part of the sample handler.

Write the client by hand when a method of the trait:

| The method | Is refused as | Why |
|---|---|---|
| returns `Future[Int]`, `Future[Boolean]` or another `Future` of a primitive | `ErasedType` | the compiler erases the type argument, so the class file does not say what to read |
| has a type parameter, comes from a generic parent trait, or takes an argument of type `Any` | `ErasedType`; an argument such as `List[A]` is `NoCodec`, or left to a codec that supports every type | the type is not known when the code runs |
| returns or takes `Option[X]`, `Seq[X]` or another type with type arguments, with a codec of `JsonCodec.of` | `NoCodec` | that codec supports plain classes only |
| takes an implicit argument other than an `ExecutionContext` | `NoCodec`, or the argument becomes part of the request when the codec supports its type | every argument but an `ExecutionContext` is the request |
| takes a Scala function (`A => B`) or a by-name argument | `FunctionArgument` | it is code, not a request |
| takes code of another kind: a `PartialFunction`, a `java.util.function.Function`, a `Runnable` | `NoCodec` with a codec of `JsonCodec.of`; not refused by a codec that supports every type | the kit knows only Scala functions and by-name arguments as code. With such a codec the request differs in every run |
| shares its name with another method that takes other arguments | `OverloadedMethod` | the two would be one operation |
| has a name that is not a call name, such as a symbolic one | `NotACallName` | the tool refuses the call |
| must send a request in another shape than the table above gives | not refused | the recording was made with another shape; the run would show request differences |

A per-method answer and a list of arguments to leave out are not built. Both can be added to `fake` later without
breaking an adapter.

### How a handler that returns a Future is run

`HandlerReplay.replay` runs `handle` inside a run loop (`RunLoop`), a new one for each run. The loop is the
`ExecutionContext` the adapter passes on as `recorded.executionContext`.

- Every task runs on the thread that called `replay`, which is the lane's thread, one after the other, in the order
  the tasks were given. The loop has no thread and no timer of its own. The same run therefore does the same things
  in the same order every time, whatever the number of lanes.
- `replay` returns when the handler's `Future` is complete and no task is left, so work that was started and not
  chained into the result has run too.
- For a handler that returns no `Future`, write `Future.successful(handler.handle(input))` in `handle`. It then
  runs on the lane's thread before the loop has anything to do.
- A failed `Future` makes `replay` throw that failure, the same object, so the run is a `new-path error` named by its
  class. An `Error`, an `InterruptedException` or a `ControlThrowable` that a `Future` boxed in an
  `ExecutionException` is thrown as itself. What `handle` throws before it returns its `Future` is thrown too.
- The failure of a callback nobody waits for is dropped (`reportFailure`), as production drops it once it has logged
  it: it does not change what the handler returns.
- When another thread, such as one of the handler's own pools, completes the `Future` that `handle` returned or one
  it is chained from, the wait of `replay` ends; the callbacks still run on the lane's thread. A wait inside a task
  is different (below).

Its limits:

- Code that takes another `ExecutionContext`, such as `ExecutionContext.global`, runs outside the loop and in no
  fixed order. Give the handler and every collaborator `recorded.executionContext`.
- `Await` and `blocking` inside a task first run what is queued, so a task may wait for a `Future` of the same loop.
  Each such wait nests in the one before it: two hundred at once are tested, and some hundreds exhaust the stack.
- Such a wait runs only what is queued when it starts. An `Await` inside a task for a `Future` whose last step is a
  callback on the loop, and whose source another thread completes later
  (`Await.result(promise.future.map(f), 5.seconds)`), does not see that callback: the lane's thread is parked in the
  wait. It ends in the `TimeoutException` of its own timeout, a `new-path error`, or with no timeout in the tool's
  time limit.
- A wait that does not go through `Await` or `blocking` (a latch, a `java.util.concurrent.Future`) for work of the
  same loop never ends, and neither does a wait for a `Future` that nothing completes. Both end when the thread is
  interrupted, which in a replay is the tool's time limit: the run is a `timeout`.
- There is no timer. A handler that schedules work for later needs a scheduler of its own, and what that scheduler
  runs is in no fixed order.
- A loop is of one run and runs nothing once that run has ended. A handler or a client kept from one run to the next
  (in a companion, a `lazy val`, a cache) still holds the loop of the run it was made in: a task given to it is
  refused with `IllegalStateException`, so the `Future` fails and the run is a `new-path error` named by that class,
  at once and not at the time limit. Build the handler inside `handle`.

### Unit-test an adapter

The engine is not needed. `RecordedCallList` is the recording of one run: list the calls production made, replay,
and assert on the output and on what was asked. From the sample's
`sample-handler-v2/src/test/scala/com/example/allocation/AllocateOrderReplaySpec.scala`:

```scala
package com.example.allocation

import munit.FunSuite
import replay.kit.RecordedCallList
import replay.kit.RecordedCallList.Call

class AllocateOrderReplaySpec extends FunSuite {

  private val recordedInput =
    """{"orderId":"order-1","member":{"id":"member-1","tier":"GOLD"},"shippingRegion":"TH-CENTRAL",""" +
      """"lines":[{"sku":"TEA","quantity":3}]}"""

  private val inStock = Call("inventory", "lookup", """{"warehouse":"BKK-1","available":8}""")
  private val granted = Call("quota", "reserve", """{"decision":"GRANTED","units":3}""")
  private val priced = Call("pricing", "quote", """{"prices":[{"sku":"TEA","unitPrice":12.50}]}""")

  private val recordedOutput =
    """{"orderId":"order-1","state":"ALLOCATED","lines":[{"sku":"TEA","status":"ALLOCATED","warehouseId":"BKK-1",""" +
      """"quantity":3,"backordered":0,"unitPrice":12.50,"discount":0.05,"total":35.62}],""" +
      """"summary":{"unitsAsked":3,"unitsAllocated":3,"unitsBackordered":0}}"""

  private val adapter = new AllocateOrderReplay

  test("an order with stock, quota and a price is allocated, and every listed call is asked") {
    val calls = RecordedCallList.of(inStock, granted, priced)

    val output = adapter.replay(adapter.input(recordedInput), calls)

    assertEquals((output, calls.neverAsked), (recordedOutput, Nil))
  }

  test("each request reaches the recording as JSON, under the names production recorded") {
    val calls = RecordedCallList.of(inStock, granted, priced)

    adapter.replay(adapter.input(recordedInput), calls)

    assertEquals(
      calls.asked.map { asked =>
        val request = asked.request.replaceAll(""""traceId":"[^"]+"""", """"traceId":"<generated>"""")
        s"${asked.service}.${asked.operation}" -> request
      },
      List(
        "inventory.lookup" -> """{"traceId":"<generated>","sku":"TEA","region":"TH-CENTRAL"}""",
        "quota.reserve" -> """{"traceId":"<generated>","memberId":"member-1","units":3}""",
        "pricing.quote" -> """{"traceId":"<generated>","region":"TH-CENTRAL","skus":["TEA"]}"""
      )
    )
  }
}
```

The file has more tests and two more imports for them. `recordedInput`, the three calls and `recordedOutput` are
JSON text in the shape of one recorded run. The handler generates a trace id per call, so the second test replaces
it before it compares.

- A listed call answers once: the first one to the asked service and operation that has not answered yet. A call
  listed twice, also as the same value, answers twice.
- Requests are kept and not compared. `calls.asked` is every call that was asked, answered or not, in order, each an
  `Asked(service, operation, request)`: assert the literal requests there. `calls.neverAsked` is the listed calls
  nothing asked for.
- A call with none left throws `RecordedCallList.Unrecorded`, which names the service and the operation. A handler
  that does not catch it makes `replay` throw that same object.
- `adapter.input(bad)` throws the JSON library's own exception, unwrapped.
- A recorded response the codec cannot read throws `AnswerNotDecoded`, with the library's exception as its cause.
- A test cannot make a `Recorded`: its constructor is the kit's. Go through `adapter.replay`, or test one fake with
  `Fake.of[T](service, codec).answeredFrom(calls)`.
- `new AllocateOrderReplay` in a test throws the same refusals the image build would report.
- Where the recorded JSON of a run comes from is in step 6 of [Add a handler](#add-a-handler).

### What each refusal means

A declaration that cannot work is refused when it is made. Each refusal is a class of its own in `replay.kit`, a
subclass of `Refused`, which is an `IllegalArgumentException`. The image build reports only the class of what an
adapter threw, so the class says the cause. The message names classes and methods of the handler's code and never a
value; read it in a unit test.

| Refusal | Thrown when | Do |
|---|---|---|
| `NotATrait` | a fake is asked of a class that is not a trait | make the handler take a trait, or write the client by hand |
| `TraitHasFields` | the trait has a field with a value (`val retries = 3`) | make it a `def` |
| `ErasedType` | a type is not known when the code runs: a method's type parameter, the `Int` of `Future[Int]`, an argument of type `Any`; also an input, an output or a codec entry whose class has type parameters | write that client by hand; wrap the input or output in a class of its own |
| `UnnamedArguments` | a method takes several arguments and its class file does not name them | compile the Java interface with `-parameters` |
| `FunctionArgument` | a method takes a Scala function or a by-name argument | write that client by hand |
| `OverloadedMethod` | two methods of the trait share a name and take different arguments | write that client by hand |
| `NotACallName` | the service, or a method's name, has not the shape of a call name | use the name production recorded; a call the tool cannot name cannot be replayed |
| `NoCodec` | the codec does not support a type a fake or an adapter needs: an argument, a return type, the input or the output | add the entry; for a type with type arguments, write that client by hand |
| `DuplicateCodec` | a codec has two entries for one class | remove one |

- `Fake.of` and `fake` throw the first seven and `NoCodec`. The methods of a trait are checked in name order, so the
  refusal a build names is the same one every time.
- The constructor of `HandlerReplay` throws `ErasedType` and `NoCodec` for the input and the output.
- `JsonCodec.of` never throws. A list with an entry for a class with type parameters (`ErasedType`) or with two
  entries for one class (`DuplicateCodec`) is refused at the first `supports`, `write` or `read`. Why: a codec is
  usually made in a companion, where a throw would reach the image build as `ExceptionInInitializerError`.
- A codec of your own may throw `NoCodec(valueType)`. The other refusals cannot be made outside the kit.

Two more exceptions come from a run, not from a declaration. Both are a `CodecFailed`, a `RuntimeException` with a
fixed message and the codec's own exception as its cause:

| Exception | Thrown when | The run is |
|---|---|---|
| `AnswerNotDecoded` | the codec cannot read the recorded response of a call as the method's return type | a `new-path error` named `replay.kit.AnswerNotDecoded`, unless the handler recovers |
| `RequestNotEncoded` | the codec cannot write an argument as the request; the recording is not asked | a `new-path error` named `replay.kit.RequestNotEncoded`, unless the handler recovers |

## The interface

The contract, which the kit implements and which an adapter may still implement directly.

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

`handler()` returns a name: a letter or underscore, then up to 63 letters, digits, underscores or hyphens. The image
build refuses any other.

## An adapter written against the contract

The same adapter of `allocate-order` without the kit, for a handler written in Scala 3 whose `handle` returns its
output and no `Future`. The clients are written by hand, one line each. This listing, and the Scala 3 test in step 6
of [Add a handler](#add-a-handler), are not compiled by this repository's build since the sample handlers moved to
the kit: they are the sample's adapter and test as they were before the move.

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
`coverage` (`com.example.allocation.*` without this class) are defaulted and not written. Registration is the same
one line as with the kit.

Either way, the sample image's second handler, `release-order`, lives in the package `com.example.release` with an
adapter of its own, so each handler's default coverage scope is its own code.

## What the tool does with an adapter

**Per run**, in this order; the first that applies decides the verdict.

| What happens | Verdict | Reason | Detail |
|---|---|---|---|
| the run's task type is not in `taskTypes()` | Couldn't replay | `out of scope` | `task type` |
| the run's recorded state is not in `states()` | Couldn't replay | `out of scope` | `state` |
| the run's `input`, `calls` or `output` is null, or `calls` or `output` is not JSON | Couldn't replay | `missing data` | the column |
| `input(..)` throws | Couldn't replay | `bad input` | `input` |
| the run exceeds its time limit | Couldn't replay | `timeout` | `REPLAY_RUN_TIME_LIMIT` |
| `replay(..)` returns text that is not JSON | Couldn't replay | `unit failed` | `output` |
| `answer` gets a service or operation that is not a name (see Paths) | Couldn't replay | `unit failed` | `call name` |
| the adapter cannot be made | Couldn't replay | `unit failed` | `adapter` |
| `answer` finds no recorded call left | Mismatch | `unrecorded call` | `<service>.<operation>` |
| `replay(..)` throws anything else | Mismatch | `new-path error` | the exception's class name |
| a difference no approved rule explains | Mismatch | `difference` | the paths |
| every difference is accepted by an approved `expected` rule | Expected mismatch | `approved rules` | the rule patterns |
| no difference left | Match | | |

**Sharing between runs.** Runs are replayed in parallel lanes. The tool makes one adapter instance per lane
(`adapterClass.getConstructor().newInstance()`), and a new one after a timeout; the timed-out thread and its adapter
are
abandoned. An instance replays one run at a time, so its fields need no synchronisation. Anything static, such as a
Scala `object` or a cache, is shared by all lanes and must be immutable or thread-safe. `replay` must be a function of
its arguments: state carried from one run to the next would make the same hour give different verdicts with a
different number of lanes. A `RecordedCalls` belongs to one run, may be called from any thread the handler starts for
that run, and refuses calls with `IllegalStateException` once the run has ended or timed out.

`handler()`, `states()`, `taskTypes()`, `coverage()` and `rules()` are read once, from an instance that never replays
a
run. They must return constants.

**Class loading.** The replay JVM supplies `replay.adapter.*` itself and loads the image's jars in their own class
loader, which sees those classes and the JDK and nothing else of the tool. So a handler repository depends on the jar
as `provided`, a copy bundled in the image is ignored, and the handler's own libraries (its Scala version, its JSON
library) cannot clash with the tool's. The kit is one of those libraries: `replay.kit.*` is loaded from the image,
never from the tool. Lane threads have the image's loader as their context class loader.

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

Before a path is stored or shown it is generalised: every segment that is not a name becomes `*`. A name has the
shape `[A-Za-z_][A-Za-z0-9_-]{0,63}`, and none of its hyphen-separated parts starts with a digit or is eight or more
hex digits. So `warehouse-id`, `x1` and `_meta` are names; a list index, a UUID, a hash, `ABC-123` and
`order-2026-12-01` become `*`. The same difference in many runs is then one group, and an id of those shapes used as
a map key is not shown. Service and operation names follow the same rule. The rule looks at the shape only, and it
costs real names that have such a part: a field `address-line-1` or `utf-8` is shown as `*`, and a call to a service
or an operation named `charge-3ds` or `deadbeef` makes the run `unit failed` with `call name`. Name fields and calls
without a part that starts with a digit; underscores are never split, so `address_line_1` is a name. A difference has
a kind: `missing` (recorded only), `added` (new only), `changed` (the value differs) or `type` (the JSON type
differs).

**Rules.** A rule is a kind on a path pattern. A pattern has the three forms of a path; a segment is a name, `*`
(exactly one segment) or `**` (any number, also none), and a service or operation is a name or `*`. Because paths are
generalised, a pattern cannot name a list index: write `state:/lines/*/total`. A `Rule` checks itself when it is
made: a pattern that is missing or not one of the three forms (the exception lists them), a missing kind, and a
reason that is missing or blank are each an `IllegalArgumentException` that says what to write. So a unit test that
touches the rules catches a bad one. A pattern
may name any segment of the plain shape; one that names an id-like segment, such as `state:/batches/ABC-123/total`, is
accepted and never matches, because that segment is always shown as `*`.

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

**Image build.** The tool's `image-build` step runs in the handler's CI. It reads the class names registered in
`META-INF/services/replay.adapter.ReplayAdapter`, loads each, reads what it says about itself, and writes each
handler's name and adapter class and the contract version into the first layer of the image. The pages list handlers
from that manifest and never run image code. The build fails with one line per fault, the fixed words and the class:

| Line | Means |
|---|---|
| `no adapter` | nothing is registered |
| `adapter class not found: <class>` | the registered name is not a class on `--class-path`; often a typo in the services file |
| `not a ReplayAdapter: <class>` | the class does not implement the interface |
| `no public no-argument constructor: <class>` | also a class that is not public; a Scala `object` has none |
| `adapter threw: <class> (<exception class>)` | the class threw while it was loaded, made or asked about itself |
| `invalid handler name: <class>` | `handler()` is not a name |
| `duplicate handler name: <class>` | two adapters share a handler name |
| `invalid rule pattern: <class> (<exception class>)` | `rules()` threw or holds a bad pattern |
| `unusable coverage scope: <class>` | the scope is empty or holds an entry the agent cannot take |
| `coverage scope matches no class: <class>` | the scope measures nothing on the class path |

`adapter threw: <class> (java.lang.NoClassDefFoundError: <missing class>)` means a jar is missing from
`--class-path`. That class name is the only part of an exception's message the build reads.

**Versioning.** The contract only ever gains default methods and static factories, and `AdapterApi.VERSION` goes up by
one when it does. An image records the version it was built against. An image built against a newer version than the
tool has is refused when a replay is started (`400`), and again by the replay JVM.

**Data safety.** Nothing an adapter returns or throws while replaying reaches a log, the database or the report except
the paths at which the output differs, the names passed to `answer`, and the class name of a thrown exception.
Exception messages, causes and stack traces are never read. What the handler prints is discarded.

## Why it is shaped this way

The requirement (section 5) asks for eight outcomes. Each one decided a part of the shape.

1. **Onboarding is small.** One class with four required members and one registration line; its rules are one line
   each. With the kit the class is a description, one codec entry per type and one line per client. Nothing is
   generated and no build plugin is needed.
2. **The tool can replay a run.** `input` and `replay` are the two steps of a replay. They are separate methods so
   that
   the tool knows which step failed: a throw from `input` is `bad input`, a replay error; a throw from `replay` is a
   `new-path error`, a Mismatch. Nobody has to remember to throw a special exception for malformed input.
3. **Calls are answered from the recording.** `RecordedCalls.answer` is the only thing a stub client calls. The
   handler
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

The contract is Java, not Scala, because a handler in any Scala version, in Java or in Kotlin can implement a Java
interface, and the replay JVM then shares nothing with the handler but this jar. `RecordedCalls` is a functional
interface so that an adapter is unit-tested by passing a lambda.

The kit is Scala and sits on the other side of that boundary. It is a library of the handler: it is compiled with
the handler's Scala version, packed into the image with the handler's jars and loaded by the image's class loader.
The replay JVM and the tool do not know it exists; they see a `ReplayAdapter`. So the kit can be tied to a Scala
version, and can change, without a change to the contract or to the tool.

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
  sample handler models failures as values in the response. On hold, not ruled out: `docs/architecture.md`,
  section 18.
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
- **Rules in a file outside the image.** The report shows "every rule of the adapter", and a rule should be reviewed
  and pinned with the code it excuses.
- **A build setting that lists adapter classes.** It moves registration away from the handler. The
  `META-INF/services` file is standard and sits beside the code.
- **A thread-local recording.** It breaks as soon as the handler uses its own threads.

Rejected at first and decided for on 2026-12-27:

- **Derived fakes** (`java.lang.reflect.Proxy` over the client trait). Why now: the owner asked that a Scala team
  write its adapter with very little code, and the kit refuses what it would have to guess (an erased type, a type
  without a codec, a name that is not a call name) when the adapter is made, so the mistake stops the image build
  and not a replay. Macros stay rejected: reflection needs no compiler plugin and no second build per Scala
  version.
- **A Scala module** (the kit). Why now: it is a library on the handler's side of the class loader, not a second
  library shared with the tool, so it ties only the handlers that choose it to a Scala version. It still ships no
  JSON library: the adapter hands it the handler's own.

## Known limits

- Against the contract, one stub line per client operation, written by hand. With the kit they are derived, within
  the limits of [How a fake is derived](#how-a-fake-is-derived): a fake is for a whole trait, and some methods need
  a client written by hand.
- The kit is for Scala 2.13 only, and its run loop has no thread and no timer
  ([its limits](#how-a-handler-that-returns-a-future-is-run)).
- With the kit, the request of a call is what the codec writes for the method's arguments. A recording made from
  another shape shows as request differences in every run; such a client is written by hand.
- A rule change needs a new image, because rules are code.
- Clocks, random values and generated ids are handled only by `ignore` or `mask` rules.
- A handler with no constructor seam for its clients cannot be adapted without changing it.
- Service and operation names are strings, or with the kit a string and a method name. A typo, or a method named
  otherwise than the recorded operation, makes every run an `unrecorded call`.
- Generalising looks at the shape of a path segment, and the shape is a guess that is wrong both ways.
  - A recorded value used as a map key passes as a name, and is stored and shown, when it starts with a letter and
    none of its hyphen-separated parts starts with a digit or is eight or more hex digits: a surname, `SKU_12345`,
    `user42`, `WH-A12`, `john_doe_1985`. Only a hyphen splits a name, so nothing joined by underscores is looked
    into. A handler whose output or requests are keyed by such values shows them in its paths. Closing this needs the
    adapter to say which paths are maps, which the contract does not have.
  - A real name with a part that looks like an id is taken for one: `address-line-1`, `utf-8`, `charge-3ds`,
    `deadbeef`. As a field it is shown as `*`, and a rule that names it never matches. As a service or an operation
    it makes every run that calls it `unit failed`.
- `bad input` does not name the field that was malformed.
- The adapter and the handler see raw recorded JSON. The replay JVM discards what they print, but an adapter that
  writes to a file or a socket of its own is not stopped.
- JSON crosses the boundary as text, so a run pays one parse and one print per input, call and output.

## Add a handler

**Before you start.** An adapter depends on three things of the recording, the export described in
`docs/architecture.md`, section 3, and the warehouse table `task_runs` with the same columns:

- `task_type`: the values that are this handler's runs are `taskTypes()`. By default that is the handler's name.
- `state`: the final states production recorded. `states()` is the ones this handler knows. To list them:
  `SELECT state, COUNT(*) FROM task_runs WHERE task_type = '<task type>' GROUP BY state`.
- `calls`: a JSON array of `{service, operation, request, response}` in the order production made them. The `service`
  and `operation` of each element are the names to pass to `calls.answer`, and `request` and `response` are the JSON
  the stub client sends and gets.

One tool deployment serves one handler repository, with one registry repository. The tool reads a single repository
(`REGISTRY_REPOSITORY`), and `PR-<n>` tags are per repository: two handler repositories pushing into one would
overwrite each other's `PR-7`.

1. **Depend on the kit and the contract.** The kit is a normal dependency and goes into the image; the contract is
   `provided`, because the replay JVM supplies it. The lines for sbt and Gradle are under
   [What to add to the build](#what-to-add-to-the-build). An adapter written against the contract needs only:

   ```scala
   libraryDependencies += "io.replay" % "replay-adapter-api" % "1.0.0" % Provided
   ```

   The tool's build publishes neither jar to a shared repository: it sets no `publishTo`, because the address and
   the credentials of one are the owner's to give. Until it does, run `sbt adapter-api/publishLocal kit/publishLocal`
   in the tool's repository, which puts both in the local Ivy repository of that machine, or copy
   `adapter-api/target/replay-adapter-api-1.0.0.jar` and `kit/target/scala-2.13/replay-kit_2.13-1.0.0.jar` into the
   handler repository's own artifact store. The contract jar has no dependencies; the kit needs the Scala 2.13
   library. `make test` does not run the publishing step, and no build outside this repository has resolved the two
   jars yet.

2. **Write the adapter class** next to the handler: a public class with a public no-argument constructor.

   With the kit, extend `HandlerReplay` as in [The complete adapter](#the-complete-adapter): a `Description`, a
   `JsonCodec` with an entry for the input, the output and every request and response type, a `fake` per client
   trait under the service name production recorded, and `handle`. The method names of a client trait must be the
   operation names production recorded. Set `taskTypes` in the description only when the recorded task type is not
   the handler's name, and `coverage` only when the code under test is not the adapter's package.

   Against the contract, implement `ReplayAdapter`. Give it `handler`, `states`, `input` and `replay`. In `replay`,
   build the handler with clients whose every operation is one call to
   `calls.answer(service, operation, requestJson)`, using the service and operation names production recorded.
   Override `taskTypes` and `coverage` in the same two cases.

   In Java or Kotlin the adapter is the same four methods. `input` and `replay` declare `throws Exception`, so a JSON
   library's checked exception needs no wrapping there. A client stub written as a lambda cannot throw a checked
   exception, so wrap the parse of the answer in one small method of the adapter.

3. **Register it**: add the class name as one line to
   `src/main/resources/META-INF/services/replay.adapter.ReplayAdapter`. One image can hold several handlers, one line
   each.

4. **Start with no rules.** Replay, read the Not a Match tab, and add a rule for each difference that is known and
   agreed: `proposed` first, to see in the Rules tab how many runs it would explain, then `approved`.

5. **Build the image in CI.** After the build has made the jars, run the tool's `image-build` command from the
   repository root. It checks the adapters (see "Image build" above), builds the image and pushes it under the commit
   and under `PR-<n>`, with plain registry HTTP and no Docker daemon.

   The command is a container built from the tool's repository (`docker build --target image-build -t
   replay-image-build .`). This build does not publish it; whoever runs the tool pushes it to a registry the CI can
   pull from, once per release of the tool.

   ```
   docker run --rm --user "$(id -u):$(id -g)" -v "$PWD:/work" \
     -e REGISTRY_USER -e REGISTRY_PASSWORD \
     replay-image-build \
     --commit "$(git rev-parse HEAD)" \
     --built-at "$(git show -s --format=%cI HEAD)" \
     --class-path "$RUNTIME_CLASS_PATH" \
     --test-jar target/orders-tests.jar \
     --source-root src/main/scala \
     --registry https://registry.example.com \
     --repository replay/orders \
     --pull-request "$PR_NUMBER"
   ```

   The checkout is mounted at the container's working directory, so every path is relative to the repository root and
   every jar must lie under it. Without Docker, `sbt stage` in the tool's repository lays the same jars out in
   `target/stage/image-build/`, and the command is `java -cp 'target/stage/image-build/*' replay.imagebuild.Main`
   with the same options.

   | Option | |
   |---|---|
   | `--commit` | the 40 hex characters of the commit, in lower case; always pushed as a tag |
   | `--class-path` | the handler's own jar and the jars it needs at run time, in loading order, separated by the platform's path separator (`:` in the container). Jar files only, each with a file name of its own: no folders, no wildcards |
   | `--test-jar` | a jar the image holds but no replay loads or measures; may be repeated. It may also be on `--class-path` |
   | `--source-root` | a folder of sources, relative to the working directory; may be repeated. The Coverage tab shows a file from the first root that has it |
   | `--registry`, `--repository` | where to push. They must name the registry and the repository the tool reads, its `REGISTRY_URL` and `REGISTRY_REPOSITORY`. A push anywhere else succeeds and the tool never lists it |
   | `--pull-request` | optional; also pushes `PR-<n>`, which the New replay page lists |
   | `--built-at` | optional; the time the image says it was built at. Default: now |
   | `REGISTRY_USER`, `REGISTRY_PASSWORD` | environment, optional, both or neither: the user to push as. Basic and Bearer-token registries are answered. They are never read from the command line and never printed, and they go only to the registry's own host and to the token service it names. The tool reads the registry with variables of the same two names (`docs/settings.md`) |

   - **The class path.** Build tools print class folders by default, which are refused. Ask for jars:

     ```
     sbt -batch -error 'export Runtime/fullClasspathAsJars'     # the handler's jar first, then its libraries
     sbt Test/package                                           # the jar for --test-jar
     ```

     The libraries lie in the build tool's cache, outside the checkout. For the container, copy them under it and
     keep their order:

     ```
     mkdir -p target/replay-jars
     RUNTIME_CLASS_PATH=""
     for jar in $(sbt -batch -error 'export Runtime/fullClasspathAsJars' | tr ':' ' '); do
       cp "$jar" target/replay-jars/
       RUNTIME_CLASS_PATH="$RUNTIME_CLASS_PATH:target/replay-jars/$(basename "$jar")"
     done
     ```

     With Maven, `mvn dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=cp.txt` writes the
     libraries; put the project's own jar in front. With Gradle, print `runtimeClasspath` after the `jar` task's
     file. The sample handler's images are built this way by `sampleImage` in the tool's `build.sbt`.
   - **The kit's jar.** It is one of the handler's libraries and must be on `--class-path`, with the Scala library:
     the replay JVM supplies the contract and nothing else. `Runtime/fullClasspathAsJars` lists both.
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
     `no public no-argument constructor: com.example.orders.OrdersReplay` (the table under "Image build" lists them),
     or what the registry answered. A registry that asks who is pushing when no credentials were given is named with
     the two variables to set. `64` the command line is wrong.

   The image is an OCI image (`application/vnd.oci.image.manifest.v1+json`) with a config
   (`application/vnd.oci.image.config.v1+json`) and three `application/vnd.oci.image.layer.v1.tar+gzip` layers:
   `manifest.json`, `sources/<source root>/…`, `jars/<file name>`.

6. **Unit-test the adapter** in the handler repository. With the kit, list the recorded calls in a
   `RecordedCallList` and assert on the output and on what was asked: [Unit-test an adapter](#unit-test-an-adapter).
   Against the contract, `RecordedCalls` has one method, so a lambda stands in for the recording:

   ```scala
   test("an order with stock, quota and a price is allocated"):
     val order = adapter.input(recordedInput)

     val output = adapter.replay(order, (service, operation, _) => recordedAnswers(s"$service.$operation"))

     assertEquals(output, recordedOutput)
   ```

   `recordedInput`, `recordedAnswers` (a `Map` from `"inventory.lookup"` and the like to the answer) and
   `recordedOutput` are JSON text copied from one recorded run.

   The tool never shows a recorded value. A report names a run by its hour and run id only. To reproduce such a run,
   someone allowed to read the production recording selects its `input`, `calls` and `output` by `run_id` from
   `task_runs` and pastes them into the test.

7. **Replay.** Open New replay, pick the `PR-<n>` image and the handler, pick the hours.
