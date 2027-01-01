# The adapter: how a handler is connected to the Replay Tool

- An adapter is one small class next to a handler, packed into the image with it.
- It tells the tool the handler's name, which recorded runs are its own, how to read a recorded input, and how to run
  the handler with its calls answered from the recording.
- A handler in Scala 2.13 writes it with **the kit** (`io.replay:replay-kit`, package `replay.kit`): a description, a
  list of codecs and one method. This guide follows that way.
- Underneath is **the Java contract** (`io.replay:replay-adapter-api`, package `replay.adapter`, Java 17, no
  dependencies). The kit implements it. A handler the kit cannot serve implements it directly:
  [The Java contract](#the-java-contract).
- The handler does not know it is being replayed: it gets ordinary client objects through its constructor.

```mermaid
flowchart LR
  subgraph jvm["Replay JVM"]
    subgraph engine["Engine loader"]
      lane["Lane"]
      calls["RecordedCalls of one run"]
    end
    subgraph image["Image loader: the jars of the image"]
      adapter["Adapter, extends the kit's HandlerReplay"]
      handler["Handler"]
      fakes["Fake clients, derived by the kit"]
    end
  end
  lane -- "input, then replay" --> adapter
  adapter -- "builds and runs, once per run" --> handler
  handler -- "calls a client trait" --> fakes
  fakes -- "answer: service, operation, request" --> calls
```

Notice: the handler, the adapter and the kit are loaded from the image, and only `replay.adapter.*` crosses the loader
boundary. The engine sees a `ReplayAdapter` and never the kit.

## Before you start

An adapter depends on three columns of the recording (the export of `docs/architecture.md`, "The export", and the
warehouse table `task_runs` with the same columns):

| Column | The adapter needs |
|---|---|
| `task_type` | the values that are this handler's runs. By default the handler's name |
| `state` | the final states this handler knows: `SELECT state, COUNT(*) FROM task_runs WHERE task_type = '<task type>' GROUP BY state` |
| `calls` | a JSON array of `{service, operation, request, response}` in the order production made them. `service` and `operation` are the names a fake must use; `request` and `response` are the JSON it sends and gets |

**First compare the recording with the client traits**, before any adapter is written. Take the `calls` of a few runs
and, for each client trait of the handler, check three things:

| In the recording | Must be | If it is not |
|---|---|---|
| `service` | one name for the whole trait | [write the client by hand](#writing-a-call-by-hand) |
| `operation` | the name of the method | give the recorded name: `fake[T](service, operations = Map("lookup" -> "stock-lookup"))` |
| `request`, `response` | what the handler's JSON library writes for the method's arguments, and reads as what it returns | write that method by hand |

A service or operation that is not a [name](#paths) cannot be replayed at all. The sample handler does not show this
step failing: its recording is made by running its v1 through its own adapter, so the names agree by construction.

The kit serves a handler that takes its clients as traits in its constructor and returns its output or a `Future` of
it. [Known limits](#known-limits) lists what it does not serve.

**The JDK.** The contract and the kit are Java 17 class files, so the module that holds the adapter compiles and runs
its tests on JDK 17 or later. A handler that is built on an older JDK gets its adapter in a module of its own. A
replay runs the handler on the tool's JDK, which is 21, with none of the handler's own JVM options:
[Known limits](#known-limits).

## Step 1. Add the kit to the build

- The kit is a normal dependency and goes into the image with the handler.
- The contract is compile-only (`compileOnly` in Gradle, `provided` in a pom): the replay JVM supplies it, and a copy
  in the image is ignored.
- The kit is built for Scala 2.13 only, with Scala 2.13.18, and brings the Scala library and nothing else. It brings
  no JSON library: the adapter hands it the handler's own.
- A handler build on an older 2.13 gets that Scala library through the kit.
- A method of a client trait with several arguments needs their names in the class file. scalac writes them; javac
  writes them only with `-parameters`.

The tool's repository publishes both jars with `./gradlew publishKit`, in Maven layout, to its `build/kit-repo`. Point
the handler's build at that folder, or upload its contents to the artifact store the handler repository uses. A
shared repository is named in the tool's build, under `publishing.repositories` in
`build-logic/src/main/kotlin/replay.published-for-handlers.gradle.kts`.

Gradle, Kotlin DSL, with the `scala` plugin (`kit-consumers/gradle/build.gradle.kts`):

```kotlin
repositories {
    // In a handler repository this is the address of its artifact store.
    maven { url = uri(layout.projectDirectory.dir("../../build/kit-repo")) }
    mavenCentral()
}

dependencies {
    // The kit goes into the image with the handler. The contract does not: the replay JVM supplies it, and the unit
    // tests need it again.
    implementation("io.replay:replay-kit_2.13:1.0.0")
    compileOnly("io.replay:replay-adapter-api:1.0.0")
    testImplementation("io.replay:replay-adapter-api:1.0.0")

    implementation("org.scala-lang:scala-library:2.13.18")
    // The handler's own JSON library; the kit brings none.
    implementation("io.circe:circe-generic_2.13:0.14.17")
    implementation("io.circe:circe-parser_2.13:0.14.17")

    // munit is a JUnit 4 runner, so Gradle runs its suites as they are.
    testImplementation("org.scalameta:munit_2.13:1.3.7")
}

// The kit and the contract are Java 17 class files, so this build needs a JDK 17 or later, and says so.
tasks.withType<ScalaCompile>().configureEach {
    scalaCompileOptions.additionalParameters = listOf("-release", "17")
}

tasks.test {
    useJUnit()
}
```

- `kit-consumers/gradle` is a complete build to copy: a handler with one client trait, its adapter with one method
  written by hand, the registration and the unit tests. It is not part of the tool's build.
- `make test-kit-consumers`, a step of `make test`, publishes the two jars, checks the names and the dependencies
  they are published with (`./gradlew checkPublishedJars`, a task of the tool's build), then builds and tests
  `kit-consumers/gradle` against them.
- `compileOnly` does not reach the tests, so the contract is named a second time as `testImplementation`. A test task
  needs `useJUnit()` to run munit suites.

sbt reads the same two jars by their poms. The lines below are expected to work; no build here tests them.

```scala
scalaVersion := "2.13.18"
scalacOptions ++= Seq("-release", "17")

resolvers += "kit-repo" at "<the address of the artifact store>"

libraryDependencies ++= Seq(
  "io.replay" %% "replay-kit" % "1.0.0",
  "io.replay" % "replay-adapter-api" % "1.0.0" % Provided
)
```

- sbt 1.10 and later refuse a Scala library newer than `scalaVersion`: raise `scalaVersion` to 2.13.18 or set
  `allowUnsafeScalaLibUpgrade := true`.

## Step 2. Write the adapter

A public class with a public no-argument constructor, next to the handler. This is the adapter of the sample handler
`allocate-order`, `sample-handler-v2/src/main/scala/com/example/allocation/AllocateOrderReplay.scala`. The handler
takes four clients in its constructor, each a trait with one method that returns a `Future`, and an implicit
`ExecutionContext`.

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

| Part | Is |
|---|---|
| `HandlerReplay[I, O]` | the adapter. `I` is the handler's input and `O` its output |
| `Description` | `handler` and `states` are required. `rules` defaults to none, `taskTypes` to the handler's name, `coverage` to the adapter's package |
| `JsonCodec` | how the input is read, the output written, and every request and response of a fake written and read |
| `fake[T](service)` | a fake of the client trait `T`, under the service name production recorded ([Step 3](#step-3-declare-the-fakes)) |
| `handle(input, recorded)` | builds the handler for one run and runs it. `recorded(fake)` is this run's client; `recorded.executionContext` is where its `Future`s run |

Rules of the shape:

- **Build the handler inside `handle`**, for each run. An adapter instance replays many runs, one at a time, and keeps
  nothing from one run to the next. A `Recorded` is valid for its run only.
- A handler that returns no `Future` is wrapped, as the sample's `ReleaseOrderReplay` does:
  `Future.successful(new ReleaseOrderHandler(recorded(stock)).handle(order))`.
- Give the handler and every collaborator `recorded.executionContext`, never `ExecutionContext.global`.
- The description and the codec may live in the companion. Everything static is shared by all lanes and must be
  immutable.
- Set `taskTypes` only when the recorded task type is not the handler's name, and `coverage` only when the code under
  test is not the adapter's package.
- Do not name a member `handler`, `states`, `rules`, `taskTypes`, `coverage`, `input` or `replay`: those are the
  contract's methods and are final.

**The codec.** `Circe.entry` ties the kit to the handler's JSON library. It is the handler's own code, shared by the
adapters of the image (`sample-handler-v2/src/main/scala/com/example/json/Circe.scala`):

```scala
package com.example.json

import io.circe.parser.decode
import io.circe.syntax._
import io.circe.{Decoder, Encoder}
import replay.kit.JsonCodec

/** How a replay adapter writes and reads a type that has a circe codec: the bytes production records. */
object Circe {

  def entry[A: Encoder: Decoder: Manifest]: JsonCodec.Entry[A] =
    JsonCodec.entry[A](_.asJson.noSpaces, decode[A](_).fold(throw _, identity))
}
```

- `JsonCodec.of(entries)` supports exactly the listed types: the input, the output, and every request and response
  type. `Int` and `java.lang.Integer` are one class.
- A type with type arguments has an entry of its own: a method that returns `Future[Option[StockLevel]]` needs
  `Circe.entry[Option[StockLevel]]`. `Manifest` is what carries the type arguments; the Scala library provides it.
- For a JSON library that finds its codecs by reflection, implement the trait `JsonCodec` directly (`supports`,
  `write`, `read`, each by `java.lang.reflect.Type`), with `supports` always true.
- A value class reaches the codec as the type it wraps.

**The rules**, in a file of their own (`AllocateOrderRules.scala`). Start with none; [Rules](#rules) says what each
kind does.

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

**The registration**: one line per adapter in `src/main/resources/META-INF/services/replay.adapter.ReplayAdapter`.
One image can hold several handlers; the sample registers two.

```
com.example.allocation.AllocateOrderReplay
com.example.release.ReleaseOrderReplay
```

## Step 3. Declare the fakes

Declare one `fake[T]("service")` per client trait, in a `val` of the adapter class. Not inside `handle`, and not in
the companion: a fake that cannot be derived then throws from the constructor, and the image build names the adapter
and the refusal.

The trait the sample's `inventory` fake is derived from
(`sample-handler-v2/src/main/scala/com/example/allocation/InventoryClient.scala`):

```scala
trait InventoryClient {
  def lookup(query: StockQuery): Future[StockLevel]
}
```

`fake[InventoryClient]("inventory")` makes `lookup` the recorded call `inventory.lookup`, with the `StockQuery` as the
codec writes it for a request and the recorded response read as a `StockLevel`.

- The service name is the constant passed to `fake`. The operation is the method's name. Both must be the names
  production recorded, or every run is an `unrecorded call`.
- `operations` gives the recorded name of a method that has another: `operations = Map("lookup" -> "stock-lookup")`.
- `leftOut` names the classes whose arguments are no part of a request, such as a context the client takes
  implicitly: `leftOut = Set(classOf[RequestContext])`. An `ExecutionContext` is always left out.
- The trait is read by reflection, once. Nothing is generated at compile time.
- [What the kit derives and what it refuses](#what-the-kit-derives-and-what-it-refuses) has the full table.

## Step 4. Unit-test the adapter

The engine is not needed. `RecordedCallList` is the recording of one run: list the calls production made, replay, and
assert on the output and on what was asked. The smallest such tests, of a handler with one client, are in
`kit-consumers/gradle/src/test/scala/com/example/allocation/AllocateOrderReplaySpec.scala`. These are from
`sample-handler-v2/src/test/scala/com/example/allocation/AllocateOrderReplaySpec.scala` (the file has more tests, and
three more imports for them):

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

  private val expectedOutput =
    """{"orderId":"order-1","state":"ALLOCATED","lines":[{"sku":"TEA","status":"ALLOCATED","warehouseId":"BKK-1",""" +
      """"quantity":3,"backordered":0,"unitPrice":12.50,"discount":0.05,"total":35.62}],""" +
      """"summary":{"unitsAsked":3,"unitsAllocated":3,"unitsBackordered":0}}"""

  private val adapter = new AllocateOrderReplay

  test("an order with stock, quota and a price is allocated, and every listed call is asked") {
    val calls = RecordedCallList.of(inStock, granted, priced)

    val output = adapter.replay(adapter.input(recordedInput), calls)

    assertEquals((output, calls.neverAsked), (expectedOutput, Nil))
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

- The unit test asserts what the new code writes. That is not always what production recorded: here v2 writes
  `warehouseId` and a total of 35.62 where v1 recorded `warehouse` and 35.63, the differences its rules are about. The
  comparison with the recorded output is the replay's.
- **Write the second test.** The request of a fake is the argument as the handler's codec writes it. A test that
  asserts the literal requests guards those bytes against the recording. The handler generates a trace id per call, so
  the test replaces it before it compares.
- A listed call answers once: the first one to the asked service and operation that has not answered yet.
- `calls.asked` is every call that was asked, answered or not, in order. `calls.neverAsked` is the listed calls
  nothing asked for. Requests are kept and not compared.
- A call with none left throws `RecordedCallList.Unrecorded`, which names the service and the operation.
- A service or an operation that is not a [name](#paths) throws `NotACallName`. In a replay it makes the run
  `unit failed`.
- Test the registration line too, with `ServiceLoader`, as both consumer builds do: a typo in it otherwise shows only
  in the image build.
- `adapter.input(bad)` throws the JSON library's own exception.
- `new AllocateOrderReplay` in a test throws the same refusals the image build would report. A test that touches the
  rules catches a bad pattern.
- One fake alone is tested with `Fake.of[T](service, codec).answeredFrom(calls)`.
- **Where the recorded JSON comes from.** The tool never shows a recorded value; a report names a run by its hour and
  run id. Someone allowed to read the production recording selects `input` and `calls` by `run_id` from
  `task_runs` and pastes them into the test; the recorded `output` is the start of the expected one.

## Step 5. Build the image

Run the tool's `image-build` command in the handler's CI, from the repository root, after the build has made the jars.
It checks the adapters, builds the image and pushes it under the commit and under `PR-<n>`, with plain registry HTTP
and no Docker daemon.

```
docker run --rm --user "$(id -u):$(id -g)" -v "$PWD:/work" \
  -e REGISTRY_USER -e REGISTRY_PASSWORD \
  replay-image-build \
  --commit "$(git rev-parse HEAD)" \
  --built-at "$(git show -s --format=%cI HEAD)" \
  --class-path "$RUNTIME_CLASS_PATH" \
  --test-jar build/libs/orders-1.0.0-tests.jar \
  --source-root src/main/scala \
  --registry https://registry.example.com \
  --repository replay/orders \
  --pull-request "$PR_NUMBER"
```

- The container is built from the tool's repository: `docker build --target image-build -t replay-image-build .`.
  Whoever runs the tool pushes it to a registry the CI can pull from.
- The checkout is mounted at the container's working directory, so every path is relative to the repository root and
  every jar must lie under it.
- Without Docker: `./gradlew stage` in the tool's repository lays the same jars out in `build/stage/image-build/`, and
  the command is `java -cp 'build/stage/image-build/*' replay.imagebuild.Main` with the same options.
- The sample handler's images are built this way by the task `pushSampleImages` of the tool's build
  (`image-build/build.gradle.kts`).

| Option | |
|---|---|
| `--commit` | the 40 hex characters of the commit, in lower case; always pushed as a tag |
| `--class-path` | the handler's own jar and the jars it needs at run time, in loading order, and the `replay-adapter-api` jar it was compiled against, separated by the platform's path separator (`:` in the container). Jar files only: no folders, no wildcards |
| `--test-jar` | a jar the image holds but no replay loads or measures; may be repeated |
| `--source-root` | a folder of sources, relative to the working directory; may be repeated. A file that lies under several roots with different content is not shown on the Coverage tab |
| `--registry`, `--repository` | where to push. They must be the tool's `REGISTRY_URL` and `REGISTRY_REPOSITORY`. A push anywhere else succeeds and the tool never lists it |
| `--pull-request` | optional; also pushes `PR-<n>`, which the New replay page lists. A number of 1 to 9 digits, without a sign or a leading 0 |
| `--built-at` | optional; the time the image says it was built at. Default: now |
| `REGISTRY_USER`, `REGISTRY_PASSWORD` | environment, optional, both or neither: the user to push as. Never read from the command line and never printed |

**The class path.** Build tools give class folders by default, which are refused. Ask for jars, and copy the
libraries under the checkout in the same order. Two tasks in the handler's `build.gradle.kts` do it:

```kotlin
// The test classes as a jar, for --test-jar: build/libs/<name>-<version>-tests.jar.
tasks.register<Jar>("testJar") {
    archiveClassifier = "tests"
    from(sourceSets.test.map { it.output })
}

// Copies the jars of the image under the checkout and writes them down as a class path, in loading order.
tasks.register("replayClassPath") {
    val contract = configurations.compileClasspath.map { classPath ->
        classPath.filter { jar -> jar.name.startsWith("replay-adapter-api") }
    }
    val jars = files(tasks.jar, configurations.runtimeClasspath, contract)
    val folder = layout.buildDirectory.dir("replay-jars")
    val written = layout.buildDirectory.file("replay-class-path.txt")
    val root = rootDir
    inputs.files(jars)
    outputs.dir(folder)
    outputs.file(written)
    doLast {
        val copies = jars.map { jar -> jar.copyTo(folder.get().asFile.resolve(jar.name), overwrite = true) }
        written.get().asFile.writeText(copies.joinToString(":") { it.relativeTo(root).path })
    }
}
```

```
./gradlew testJar replayClassPath
RUNTIME_CLASS_PATH=$(cat build/replay-class-path.txt)
```

- The two tasks are a recipe to adapt: the build under `kit-consumers/` stops at the unit test and builds no image,
  so no build here runs them. The tool's own build hands the same jars to the command for the sample handlers
  (`image-build/build.gradle.kts`).
- An sbt build lists the same jars: `Test/package` for the test jar, `export Runtime/fullClasspathAsJars` for its own
  jar and the jars it runs with, and the `replay-adapter-api` jar of `export Compile/externalDependencyClasspath`.
  Jar files, copied under the checkout, in loading order. No build here runs that either.
- The kit's jar and the Scala library must be on `--class-path`: the replay JVM supplies the contract and nothing
  else. `runtimeClasspath` holds both.
- The contract is compile-only, so it is not among the run-time jars and is added by name. The image records the
  version that jar states, which is how a tool that is too old refuses the image. The jar itself is left out of the
  image.
- Pass the commit's time as `--built-at`, as above, and a re-run of the same commit pushes the same image digest.

**Exit status.** `0` pushed; the tags and the image digest are printed. `64` the command line is wrong. `1` not
pushed: one line per thing to fix on standard error, or what the registry answered. An adapter's fault is its fixed
words and the class:

| Line | Means |
|---|---|
| `no adapter` | nothing is registered |
| `no replay-adapter-api jar on the class path` | the contract's jar is missing from `--class-path` |
| `adapter class not found: <class>` | the registered name is not a class on `--class-path`; often a typo in the services file |
| `not a ReplayAdapter: <class>` | the class does not implement the contract |
| `no public no-argument constructor: <class>` | also a class that is not public; a Scala `object` has none |
| `adapter threw: <class> (<exception class>)` | the class threw while it was loaded, made or asked about itself. With the kit the exception class is the refusal, such as `replay.kit.NoCodec` |
| `adapter threw: <class> (java.lang.NoClassDefFoundError: <missing class>)` | a jar is missing from `--class-path` |
| `adapter threw: <class> (java.lang.ExceptionInInitializerError: <exception class>)` | the companion, or an object it reads, threw that class. `replay.adapter.InvalidRule` is a `Rule` that cannot be one; make the adapter in a unit test to read which |
| `invalid handler name: <class>` | `handler` is not a letter or underscore, then up to 63 letters, digits, underscores or hyphens |
| `duplicate handler name: <class>` | two adapters share a handler name |
| `invalid rule pattern: <class> (<exception class>)` | `rules()` threw or holds a bad pattern |
| `unusable coverage scope: <class>` | the scope is empty or holds an entry the agent cannot take |
| `coverage scope matches no class: <class>` | the scope measures nothing on the class path; often an adapter in a package of its own |

**Then replay.** Open New replay, pick the `PR-<n>` image and the handler, pick the hours. Read the Not a Match tab
and add a rule for each difference that is known and agreed: `proposed` first, to see in the Rules tab how many runs
it would explain, then `approved`. A rule change needs a new image.

## What the kit derives and what it refuses

What a fake makes of the client trait:

| Of the trait | Becomes |
|---|---|
| every public abstract method, its parents' included, that no parent implements | the recorded call `<service>.<method name>`, or the operation that `operations` gives for it |
| one argument | the request: that argument as the codec writes it |
| several arguments | the request: one JSON object keyed by the argument names, in order |
| no argument | the request `{}` |
| an argument that is an `ExecutionContext` or of a class in `leftOut` | left out of the request |
| any other argument, an implicit one too | part of the request |
| the return type, or the `A` of `Future[A]` | what the recorded response is read as |
| a type parameter of a generic parent (`trait Orders extends Repository[Order]`) or of the trait itself (`fake[Repository[Order]]`) | the type it stands for |
| `Unit` or `Future[Unit]` | the call is asked and its response dropped |
| a concrete method | runs its own code over the faked ones |

- Every abstract member is a call: also `def name: String`, an abstract `val` and the `close()` of `AutoCloseable`.
- A client asks the recording at once, on the calling thread. A method that returns a `Future` gets one that is
  already complete, failed when the call failed. Any other method throws the failure.
- A checked exception that a concrete method throws, one that extends `Exception` and not `RuntimeException`, reaches
  the handler wrapped in `java.lang.reflect.UndeclaredThrowableException`, so a `catch` of its own class does not
  match. Declare it on the trait's method, `@throws[StockUnavailable]`, and it arrives as itself. The failure of a
  `Future` is never wrapped.
- A fake is derived for the whole trait or not at all. For a trait with a method that cannot be derived,
  [write that method by hand](#writing-a-call-by-hand) and the others stay derived.

What the kit refuses. A declaration that cannot work throws when it is made, which for an adapter is its constructor
and so the image build. Each refusal is a class in `replay.kit`, a subclass of `Refused`. The image build reports only
the class; the message names classes and methods and never a value, so read it in a unit test.

| Refusal | Thrown when | Do |
|---|---|---|
| `NotATrait` | a fake is asked of a class that is not a trait | make the handler take a trait, or [write the client by hand](#writing-a-call-by-hand) |
| `TraitHasFields` | the trait has a field with a value (`val retries = 3`) | make it a `def` |
| `ErasedType` | a type is not known when the code runs: a method's type parameter, the `Int` of `Future[Int]` or of `Option[Int]`, an argument of type `Any`; also a codec entry with `Any` in its type | write that method by hand |
| `UnnamedArguments` | a method takes several arguments and its class file does not name them | compile the Java interface with `-parameters` |
| `FunctionArgument` | a method takes a Scala function (`A => B`) or a by-name argument | write that method by hand |
| `OverloadedMethod` | two methods of the trait share a name and take different arguments | write all but one of them by hand |
| `UnknownMethod` | `operations` names a method that is no recorded call of the trait | correct the method's name |
| `NotACallName` | the service, or an operation, is not a name ([Paths](#paths)) | use the name production recorded, for a method through `operations` |
| `NoCodec` | the codec does not support a type a fake or the adapter needs: an argument, a return type, the input or the output. An entry for `X` is none for `Option[X]` | add the entry for that very type; put the class of an argument that is not sent into `leftOut` |
| `DuplicateCodec` | a codec has two entries for one type | remove one |

- `JsonCodec.of` itself never throws: a list that cannot work is refused at the codec's first use, which is the
  adapter's constructor.
- The methods of a trait are checked in name order, so a build names the same refusal every time.
- Not refused, and wrong: a method whose recorded request has another shape than the first table gives. Every run
  then shows request differences. Write that method by hand.

Two more exceptions come from a run, not from a declaration. Each has a fixed message and the codec's own exception as
its cause, and makes the run a `new-path error` named by its class unless the handler recovers:

| Exception | Thrown when |
|---|---|
| `replay.kit.AnswerNotDecoded` | the codec cannot read the recorded response of a call as the method's return type |
| `replay.kit.RequestNotEncoded` | the codec cannot write an argument as the request; the recording is not asked |

## Writing a call by hand

When a method of a client trait cannot be derived, extend the trait and `replay.kit.HandWritten` in a trait of your
own, write that method there, and declare the fake of your trait. Every other method stays derived and checked. From
`kit-consumers/gradle`, whose `InventoryClient` has a method that returns `Future[Int]`:

```scala
trait InventoryClient {

  /** None for a SKU the inventory does not know. */
  def lookup(query: StockQuery): Future[Option[StockLevel]]

  /** The units of a SKU that are on their way from its supplier. */
  def incoming(sku: String): Future[Int]
}

trait ReplayedInventoryClient extends InventoryClient with HandWritten {

  def incoming(sku: String): Future[Int] =
    Future.fromTry(Try(recordedCall("incoming", sku.asJson.noSpaces)(decode[Int](_).fold(throw _, identity))))
}
```

The adapter declares `fake[ReplayedInventoryClient]("inventory")`, and `recorded(inventory)` is the handler's
`InventoryClient`. `recordedCall(operation, request)(decode)` is one call to the fake's service:

- `operation` is the recorded operation, a constant. Nothing checks it when the adapter is made: a unit test of the
  adapter does.
- `request` is the request as a JSON document, in the shape production recorded it.
- `decode` reads the recorded response. What it throws becomes the cause of an `AnswerNotDecoded`.
- `Future.fromTry(Try(...))` gives the handler a failed `Future`, as a derived method does, where
  `Future.successful(...)` would throw.

A client that is no trait, or whose methods are recorded under several services, is written whole, as a plain
implementation made inside `handle`. Its methods ask `recorded.call`, which takes the service too:

```scala
def call[A](service: String, operation: String, request: String)(decode: String => A): A
```

## How a run executes

`replay` runs `handle` inside a run loop, a new one for each run. The loop is `recorded.executionContext`.

- Every task runs on the lane's thread, one after the other, in the order given. The loop has no thread and no timer
  of its own. The same run does the same things in the same order, whatever the number of lanes.
- The first run a lane replays is replayed twice: once with its result dropped, to load the classes, and once to be
  counted. A handler that is kept from one run to the next therefore already fails in the first run counted.
- `replay` returns when the handler's `Future` is complete and no task is left.
- A failed `Future` makes `replay` throw that failure, so the run is a `new-path error` named by its class.
- The failure of a callback nobody waits for is dropped: it does not change what the handler returns.

What the tool makes of each run, and the order in which it checks, is the table of `docs/architecture.md`, "Verdicts
and reasons": the first row that applies decides the verdict and the reason.

### Call matching

- The candidates for a call are this run's recorded calls to the same service and operation that have not answered
  yet.
- The first whose request equals the new request, after approved `ignore` and `mask` rules, answers.
- If none is equal, the one whose request differs in the fewest places answers (the earliest recorded on a tie), and
  those differences are reported.
- As long as every request equals a recorded one, a service called several times in a run is therefore matched by
  what was asked, not by the order of asking. Once a request differs, the order matters: it may take the answer of a
  recorded call that a later request equals, and that later request then differs too. Read the first request
  difference of a run first.
- If no candidate is left the run is an `unrecorded call`. The tool records that first, then throws from this call and
  from every later call of the run, so a handler that catches the exception cannot produce a Match. Only the run time
  limit goes before it: a handler that catches the exception and tries again until the limit is a `timeout`, so let
  the exception pass.
- A recorded call the new code never asked for is a `missing` difference at `call:<service>.<operation>`.

### Paths

Every difference is named by a path, never by a value.

| Path | Where |
|---|---|
| `state:/<segments>` | in the output |
| `call:<service>.<operation>:request/<segments>` | in the request of a call |
| `call:<service>.<operation>` | a recorded call the new code does not make |

- A difference has a kind: `missing` (recorded only), `added` (new only), `changed` (the value differs) or `type`
  (the JSON type differs).
- Before a path is stored or shown, every segment that is not a name becomes `*`. A name has the shape
  `[A-Za-z_][A-Za-z0-9_-]{0,63}`, and none of its hyphen-separated parts starts with a digit or is eight or more hex
  digits.
- So `warehouse-id`, `x1` and `_meta` are names; a list index, a UUID, a hash, `ABC-123` and `order-2026-12-01`
  become `*`. The same difference in many runs is then one group.
- Service and operation names follow the same rule. One that is not a name makes the run `unit failed` with
  `call name`.

### Rules

A rule is a kind on a path pattern, `approved` or `proposed`, with a reason: `Rule.expected(pattern).approved(why)`.

| Kind | Effect |
|---|---|
| `ignore` | drops every difference at or under the path, also when matching calls |
| `presence` | drops `changed` and `type`: the field must be there, its value is not compared |
| `mask` | drops `changed`, also when matching calls; keeps `type`, `missing` and `added` |
| `expected` | accepts the differences at the path; a run whose differences are all accepted is an Expected mismatch |

- A pattern has the three forms of a path. A segment is a name, `*` (exactly one segment) or `**` (any number, also
  none). A service or operation is a name or `*`.
- Paths are generalised, so a pattern that names a list index or anything else that looks like an id would never match,
  and is refused: write `state:/lines/*/total`, and `state:/member/*` for the field `address-line-1`.
- A proposed rule changes no verdict. The report counts the runs it would apply to.
- The report lists every rule with the number of runs it applied in, including rules no run hit.
- A `Rule` checks itself when it is made: a bad pattern, a missing kind or a blank reason is a
  `replay.adapter.InvalidRule`, whose message says what to write. A scope is refused as `InvalidCoverageScope`.

### Coverage

- `coverage` says which classes are the code under test, as class-name patterns for the JaCoCo agent. The default is
  the adapter's own package and its sub-packages.
- An entry may hold letters, digits and `_ . $ * ?` only, and a scope includes at least one pattern.
- Whatever the scope, the tool leaves out the adapter class with everything nested in it, the image's test jars and
  classes named `*Spec` or `*Test`.
- The methods Scala 2 adds to a case class, its companion or an object are left out as well (`copy`, `equals`, `apply`,
  the accessors of the parameters and the like), and so are the classes circe's derivation makes. A line that holds
  nothing else has no colour. What you wrote is measured, an overridden `toString` included, and a line is partly
  covered when some of it, such as one side of an `if`, never ran.
- Write a `copy` or `productPrefix` of your own, and an `apply` or `unapply` of the companion, on another line than the
  one that declares the case class. On that line it is taken for the compiler's and is not measured.
- Other code of the compiler counts, and can leave a line partly covered on which you see no branch: the methods a
  class or object gets from a trait it extends, the default value of a parameter, the setter of a `var` parameter, the
  accessor of a `val`, a `lazy val`, the companion of a case class declared inside a class, a trait or a method, and
  every method of a case class of Scala 3.
- Give each handler of an image a package of its own, as the sample does (`com.example.allocation`,
  `com.example.release`), so each default scope is that handler's code.

## Known limits

The kit:

- It is for Scala 2.13 only. A handler in another language or Scala version implements the contract.
- A handler with no constructor seam for its clients cannot be adapted without changing it.
- A fake has one service for the whole trait, and its request is what the codec writes for the method's arguments.
- The `Int` of an `Option[Int]` or a `Map[String, Int]` is not in the class file, nor is any other primitive type
  argument of a client's method, so such a method is written by hand.
- The run loop has no timer. A handler that schedules work for later needs a scheduler of its own, and what that
  scheduler runs is in no fixed order.
- Code that takes another `ExecutionContext`, such as `ExecutionContext.global`, runs outside the loop and in no
  fixed order.
- `Await` and `blocking` inside a task first run what is queued, so a task may wait for a `Future` of the same loop.
  Each such wait nests in the one before it; some hundreds at once exhaust the stack.
- An `Await` inside a task for a `Future` that another thread completes later, and whose last step is a callback on
  the loop, does not see that callback. It ends in its own `TimeoutException`, a `new-path error`.
- A wait that does not go through `Await` or `blocking` (a latch, a `java.util.concurrent.Future`) for work of the
  same loop never ends. The run is a `timeout`.
- A handler or a client kept from one run to the next (in a companion, a `lazy val`, a cache) holds the loop of the
  run it was made in. A task given to it is refused with `replay.kit.RunHasEnded`, so every
  run is a `new-path error` of that class.

Every adapter:

- A rule change needs a new image, because rules are code.
- The handler runs on the tool's JDK 21, with a cleared environment and fixed options: no JVM option, system property,
  environment variable, time zone or locale of the handler's own deployment reaches it. The time zone and the locale
  are the defaults of the tool's container. A handler whose output depends on them, or a library that needs
  `--add-opens`, differs or fails in every run, whatever the change under test.
- Clocks, random values and generated ids are handled only by `ignore` or `mask` rules.
- Call matching follows the order of asking once a request differs from every recorded one ("Call matching"): one
  changed request can show as differences in the calls after it.
- A handler that catches the exception of an unrecorded call and tries again without end is a `timeout`, not an
  `unrecorded call`.
- A typo in a service name, or a method named otherwise than the recorded operation, makes every run an
  `unrecorded call`.
- `bad input` does not name the field that was malformed.
- Generalising looks at the shape of a path segment, and the shape is a guess that is wrong both ways:
  - A recorded value used as a map key passes as a name, and is stored and shown, when it starts with a letter and
    none of its hyphen-separated parts starts with a digit or is eight or more hex digits: a surname, `SKU_12345`,
    `user42`, `WH-A12`. Only a hyphen splits a name. A handler whose output or requests are keyed by such values
    shows them in its paths.
  - A real name with a part that looks like an id is taken for one: `address-line-1`, `utf-8`, `charge-3ds`,
    `deadbeef`. As a field it is shown as `*`, and a rule has to write `*` for it. As a service or an operation
    it makes every run that calls it `unit failed`. Underscores are never split: `address_line_1` is a name.
- Coverage names a source file by its package and file name. Two files that share both, in two modules of one
  repository, are counted as one file, and its text is not kept (`in several source roots`).
- The adapter and the handler see raw recorded JSON. The replay JVM discards what they print, but an adapter that
  writes to a file or a socket of its own is not stopped.
- The code of an image, its libraries included, runs in the process that reads the recording, and can read that
  process's bucket credentials. They open the whole export: every hour, every handler's runs, and the personal columns
  the tool itself never reads. A library that sends its environment somewhere, as an error reporter may, sends them
  along. What a deployment does about it: `docs/architecture.md`, "What the tool leaves to its deployment".
- JSON crosses the boundary as text, so a run pays one parse and one print per input, call and output.
- One tool deployment reads one registry repository (`REGISTRY_REPOSITORY`), and `PR-<n>` tags are per repository:
  two handler repositories pushing into one would overwrite each other's `PR-7`.
- Recorded context, recorded call failures and call-order checks are not built: `docs/architecture.md`, "Other kinds
  of adapter later".

## The Java contract

Reference. The kit implements it; write against it only for a handler the kit cannot serve. The Javadoc of
`adapter-api/src/main/java/replay/adapter/` is the full text.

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

public final class Name {
  public static boolean isName(String text);           // what a service, an operation or a field may be called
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

An adapter implements `ReplayAdapter`, calls `RecordedCalls` and builds `Rule` values. Inputs, requests, answers and
outputs cross the boundary as JSON text, in the shape production recorded them.

The smallest adapter and its unit test, from `adapter-api/src/test/scala/replay/adapter/ReplayAdapterSpec.scala`
(Scala 3). `RecordedCalls` has one method, so a lambda stands in for the recording:

```scala
/** The smallest adapter: the four required members and nothing else. */
private final class GreetingReplay extends ReplayAdapter[String]:
  def handler: String = "greet"
  def states: JavaSet[String] = JavaSet.of("GREETED")
  def input(recordedInput: String): String = recordedInput
  def replay(name: String, calls: RecordedCalls): String = calls.answer("phrases", "lookup", name)

private val adapter = GreetingReplay()

test("an adapter is unit-tested by passing the recorded calls as a lambda"):
  val output = adapter.replay("Ada", (service, operation, request) => s"$service.$operation answered $request")

  assertEquals(output, "phrases.lookup answered Ada")
```

A real adapter builds the handler in `replay` with clients whose every operation is one call to
`calls.answer(service, operation, requestJson)`, and returns the handler's output as JSON text. Registration and the
image build are those of steps 2 and 5. Its build needs only `replay-adapter-api`, as `provided`.

| Rule of the contract | |
|---|---|
| One instance per lane | The engine makes one adapter instance per lane with the no-argument constructor, and a new one after a timeout. An instance replays one run at a time, so its fields need no synchronisation |
| A run may be replayed twice | The first run of a lane always is, once to load the classes and once to be counted |
| Static is shared | A Scala `object`, a companion or a cache is shared by all lanes and must be immutable or thread-safe |
| `replay` is a function of its arguments | State carried from one run to the next would make the same hour give different verdicts with a different number of lanes |
| All work is finished when `replay` returns | Block on anything asynchronous. The kit's run loop does this for a `Future` |
| A `RecordedCalls` belongs to one run | It may be called from any thread the handler starts for that run, and refuses calls with `IllegalStateException` once the run has ended or timed out |
| Do not catch what `answer` throws | The verdict is recorded before the throw and holds whatever the handler does |
| The description is constant | `handler()`, `states()`, `taskTypes()`, `coverage()` and `rules()` are read from an instance that never replays a run |
| Class loading | The replay JVM supplies `replay.adapter.*` and loads the image's jars in their own class loader, which sees those classes and the JDK and nothing else of the tool. The handler's libraries cannot clash with the tool's. Lane threads have the image's loader as their context class loader |
| Versioning | The contract only gains default methods and static factories, and `AdapterApi.VERSION` goes up by one when it does. An image records the version it was built against. An image built against a newer version than the tool has is refused when a replay is started (`400`), and again by the replay JVM |
| Data safety | Nothing an adapter returns or throws while replaying reaches a log, the database or the report except the paths at which the output differs, the names passed to `answer`, and the class name of a thrown exception. Messages, causes and stack traces are never read. What the handler prints is discarded |

## Design notes

- **The contract is Java.** A handler in any Scala version, in Java or in Kotlin can implement a Java interface, and
  the replay JVM shares nothing with the handler but that jar.
- **The kit is a library of the handler**, not of the tool. It is compiled with the handler's Scala version and
  loaded by the image's class loader, so it can change, or gain a sibling for another Scala version, without a change
  to the contract or the tool.
- **Fakes are derived by reflection, not by macros.** Reflection needs no compiler plugin and no second build per
  Scala version. What it would have to guess (an erased type, a type without a codec, a name that is not a call name)
  is refused when the adapter is made, so the mistake stops the image build and not a replay.
- **The kit ships no JSON library.** Requests must be the bytes production recorded, and those come from the
  handler's own library.
- **`input` and `replay` are separate methods**, so the tool knows which step failed: `bad input` or
  `new-path error`. No adapter has to throw a special exception for a malformed input.
- **One adapter instance per lane and one `RecordedCalls` per run** give isolation without a second type to
  implement. A thread left over from a timed-out run cannot take the next run's answers.
- **Calls are matched by what was asked**, not by order and not by a key the adapter declares. A wrong key would make
  every run an `unrecorded call`.
- **Rules are code in the image**, so a rule is reviewed and pinned with the code it excuses. The two-step factory
  makes every rule say whether it is approved, and why.
- **Registration is `META-INF/services`**: standard, and beside the code. The image build writes the list of handlers
  into the image, so the pages never run image code.
- **The contract grows by addition only**, with a version in the image, in place of versioned packages.
