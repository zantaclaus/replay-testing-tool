# Replay Tool: architecture

`docs/requirement.md` says what the tool must do. This document says how it is built and why. Words are those of
[glossary.md](glossary.md) and are used the same way in code, API, database and pages.

Contents: [1. Processes](#1-processes) · [2. Modules](#2-modules) · [3. The export](#3-the-export) ·
[4. The adapter](#4-the-adapter) · [5. Verdicts and reasons](#5-verdicts-and-reasons) ·
[6. Replaying an hour](#6-replaying-an-hour) · [7. Queue, leases, finalize](#7-queue-leases-finalize) ·
[8. Coverage](#8-coverage) · [9. Images](#9-images) · [10. The speed test](#10-the-speed-test) · [11. API](#11-api) ·
[12. Pages](#12-pages) · [13. Settings](#13-settings) · [14. Data safety](#14-data-safety) ·
[15. The sample handler and mock data](#15-the-sample-handler-and-mock-data) · [16. Tests](#16-tests) ·
[17. Other kinds of adapter later](#17-other-kinds-of-adapter-later)

## 1. Processes

The diagram of the processes and what they talk through is in [overview.md](overview.md), "The parts". The replay
JVM has no line to Postgres, and recorded runs reach the tool's own process only in the speed test.

- **Tool instance**: HTTP API, pages, queue worker, replay JVM supervisor, finalize. The only writer to Postgres.
- **Replay JVM**: child process of an instance. Runs the engine; loads the image's jars in their own class loader;
  runs under the JaCoCo agent when coverage is on. Reads runs from S3, replays them in lanes, sends back counts,
  groups, non-Match runs and coverage data. It has no database driver and no database credentials.
- A replay JVM is **bound to one replay**. The instance keeps it across that replay's hours and starts a new one only
  when it moves to another replay. JVM start is paid once per replay and instance, the JIT stays warm, and coverage
  per replay is exact (section 8).

## 2. Modules

One Gradle build of many modules, Scala 3 LTS, JDK 21. Two parts are not Scala 3: `adapter-api` is Java 17, and `kit`,
the sample handlers and `coverage-fixture` are Scala 2.13, the Scala of the handlers the kit serves.

The build names JDK 21 once, as a Gradle toolchain: every module is compiled, documented, tested and run with it,
whatever JDK starts Gradle. It is the JDK of the images. Gradle does not download a JDK: without a JDK 21 on the
machine the build stops and says so.

| Module | Package | Job | Depends on |
|---|---|---|---|
| `adapter-api` | `replay.adapter` | The handler contract. Java 17, no dependencies, published for handler repositories | |
| `domain` | `replay.domain` | The shared vocabulary: Hour, Verdict, Reason, Difference, RulePattern, NonMatchRun | circe |
| `protocol` | `replay.protocol` | Frames between tool and replay JVM, their codec, the version; the engine's command line and environment (`EngineCommand`) and what `describe` writes, so the tool and the engine cannot drift | domain |
| `recording` | `replay.recording` | Reading the export: hour folders, Parquet schema, row groups in ranges from S3. Read-only | domain, parquet, AWS S3 |
| `registry-auth` | `replay.registryauth` | Answering a registry that asks who is there, without the HTTP: credentials, the `WWW-Authenticate` challenge, the token service's answer, and the rule that only the registry's own origin is told. One copy for the two modules that talk to a registry | circe |
| `image-adapters` | `replay.engine.image` | What the replay JVM and `image-build` both do with an image: load its adapters in a class loader of their own and describe them. Apart from `engine`, so that the CI command carries no Parquet, S3 or Hadoop jar | adapter-api, protocol |
| `engine` | `replay.engine` | Main class of the replay JVM and of `describe` | image-adapters, recording |
| `image-build` | `replay.imagebuild` | CLI for CI: describes the adapters, builds the three layers, pushes to a registry | image-adapters, registry-auth |
| `tool` | `replay.tool.*` | The service | protocol, recording, registry-auth |
| `kit` | `replay.kit` | Writes the adapter of a Scala handler: fakes derived from client traits, a run loop for handlers that return a `Future`, a recording for unit tests. Scala 2.13, published for handler repositories. Runs inside the image, never in the tool (section 4) | adapter-api (provided) |
| `sample-handler-v1`, `-v2`, `-v2-approved` | `com.example.allocation` | The handler under test with its adapter, written with the kit. Scala 2.13. Stands in for another repository | kit, adapter-api (provided) |
| `coverage-fixture` | `com.example.parcel` | What the coverage tests of `tool` measure, under `tool/src/test/coverage-fixture`. Scala 2.13. In no image | circe |
| `mock-data` | `replay.mockdata` | Runs v1 over generated inputs, records the runs, writes the export and the warehouse rows | recording, adapter-api; loads `sample-handler-v1` from its class path at run time |
| `web` | TypeScript | The pages | the HTTP API |
| `e2e` | TypeScript, Playwright | End-to-end tests against the compose stack | everything |

```mermaid
flowchart TD
  tool --> protocol
  tool --> recording
  tool --> registryauth["registry-auth"]
  engine --> imageadapters["image-adapters"]
  engine --> recording
  imagebuild["image-build"] --> imageadapters
  imagebuild --> registryauth
  imageadapters --> adapterapi["adapter-api"]
  imageadapters --> protocol
  protocol --> domain
  recording --> domain
  mockdata["mock-data"] --> recording
  mockdata --> adapterapi
  mockdata -. "loads v1 at run time" .-> samples["sample-handler-v1, -v2, -v2-approved"]
  samples --> kit
  samples -- "provided" --> adapterapi
  kit -- "provided" --> adapterapi
  web -- "HTTP API" --> tool
```

Notice: an arrow reads "depends on" (each module's `build.gradle.kts`). `tool` and `engine` meet only in `protocol`,
`recording` and `domain`, and of these modules only the sample handlers depend on `kit`. `image-build` reaches the
adapters through `image-adapters` and not through `engine`.

`kit-consumers/` is not in the graph: its build is outside this one and takes `kit` and `adapter-api` as the jars
`./gradlew publishKit` writes to `build/kit-repo`, as a handler repository does.

The build's own files:

| File or folder | Holds |
|---|---|
| `settings.gradle.kts` | the modules |
| `<module>/build.gradle.kts` | what the module depends on, and what only it needs |
| `build-logic/` | what modules share, as plugins a module names (next table), with the tasks behind them and tests of its own |
| `gradle/libs.versions.toml` | the version of every library, once |
| `build.gradle.kts` at the root | `stage`, which lays out what the Docker images copy; `publishKit`; and `checkPublishedJars`, which holds the names and the dependencies the two jars are published with |

| Plugin | Gives the module that names it |
|---|---|
| `replay.module` | what every module has: JDK 21, jars that are the same byte for byte from the same classes, the test settings and the counts of the tests, its test classes as a library for other modules, the tasks `format` and `formatCheck`, and `classPathChecks` with the two checks every module runs |
| `replay.scala3-module`, `replay.scala213-module` | the Scala and its compiler flags |
| `replay.read-only-bucket` | the check `noBucketWrites` |
| `replay.container-tests` | Testcontainers, and where its tests find the Docker of Colima; for a module whose tests start containers |
| `replay.sample-handler` | Scala 2.13 with the JSON library of the handler, and its source folders for the builds that show source lines |
| `replay.published-for-handlers` | publishing to `build/kit-repo` with a POM, a sources jar and a documentation jar. `adapter-api` and `kit` each name their jar with `publishedAs` |
| `replay.scala-format` | the format tasks. The root names it too, for the sources of `kit-consumers/gradle` |
| `replay.test-totals` | for the root alone: the counts at the end of a build that ran tests |

The test JVMs of the modules run one at a time: the tests start containers and JVMs of their own, and some measure
time.

**Build checks.** Every module has one task, `classPathChecks`, that runs the checks of its class paths. The tests
of a module depend on it, so every `./gradlew test` runs them. `./gradlew stage` depends on it for `tool`, `engine`
and `image-build`, so the Docker build cannot make an image from what the tests would refuse. A new check hangs on
`classPathChecks`.

| Check | In | Fails when |
|---|---|---|
| `compatibleScalaLibraries` | every module | the Scala libraries on a class path may not fit together (below) |
| `noHadoopFileSystems` | every module | `hadoop-aws`, `hadoop-hdfs` or a `hadoop-mapreduce` library other than `hadoop-mapreduce-client-core` is on a class path (section 3) |
| `noBucketWrites` | `tool`, `engine` | a class of the module, or of a module it runs with, names `PutObject`, `DeleteObject` or a multipart upload (section 3) |
| `noEngineInTool` | `tool` | `engine` or `adapter-api` is on a class path the main code of `tool` is compiled or run with, directly or through another module |

- The first two read the four class paths of a module: those its main code and its tests are compiled and run with.
- `noEngineInTool` is the check of the rule that `tool` and `engine` meet only in `protocol`, `recording` and
  `domain`. It does not read the class paths of the tests of `tool`.
- `compatibleScalaLibraries`, `noHadoopFileSystems` and `noEngineInTool` read the names of what a class path
  resolves to, and download no jar for it. `noBucketWrites` reads the class files of our own modules.

`compatibleScalaLibraries` refuses two mixes that Gradle resolves without a word and that fail at run time:

- Two libraries ask for two versions of a third. Gradle takes the highest. The check fails when the version taken
  may not be compatible with the one a library asks for.
- One library is on a class path for Scala 2.13 and for Scala 3, as `circe-core_2.13` beside `circe-core_3`: to
  Gradle these are two libraries, with the same classes. A library that is there for Scala 2.13 alone is allowed on
  a Scala 3 class path.

Its limits: it reads only libraries whose name ends in `_2.13` or `_3`, and it holds every version to early-semver,
in which a minor version of 0.x, and a major version after that, may break what was compiled before it. Most of
these libraries declare early-semver, not all. For one that does not, a pass is no proof and a failure can be a
false alarm. The version rule and the rule of the two Scalas have tests in `build-logic/src/test/kotlin`, which
`./gradlew :build-logic:check` runs and `./gradlew test` does not.

Two checks are not of a class path. `checkPublishedJars` reads `build/kit-repo` after `publishKit`: it fails when a
jar is published under another name than `replay-adapter-api` and `replay-kit_2.13`, when a POM names other
dependencies than the Scala library and, as `provided`, the contract, or when a Gradle `.module` file lies beside a
POM. And a warning of scaladoc in `kit`, such as a broken link, fails `./gradlew :kit:scaladoc`, and with it
`./gradlew publishKit`. `make test-kit-consumers` runs both; `./gradlew test` runs neither.

`tool` packages, one job each. Each owns its SQL; there is no separate persistence layer and no trait with a single
implementation.

| Package | Job |
|---|---|
| `settings` | Environment to a validated `Settings` |
| `api` | Routes, request validation, JSON, static pages |
| `replays` | Starting, listing, reading and stopping replays |
| `queue` | Claiming hours, leases, attempts, the reaper, saving an hour, the instance registry |
| `supervisor` | The replay JVM process and the protocol client |
| `worker` | The loop that ties queue, images and supervisor together, the instance's back-off, and the pulse `/liveness` answers from |
| `images` | Registry client, references and pins, pull, disk cache |
| `coverage` | Description cache, merge, analysis, source text |
| `report` | Finalize: totals, groups, rules, hours, coverage; and the cleanup after it |
| `speedtest` | The speed test |
| `health` | Health checks and readiness |
| `database` | Migrations, the connection pool, how hours, fixed words, leases and intervals are written, which errors may pass |
| `vocabulary` | The fixed words more than one package uses: replay status, replay failure, report warning, totals |

**Stack and why.** `tool` uses cats-effect 3, http4s (ember), doobie, fs2, circe, Flyway. The service is leases,
heartbeats, deadlines, cancellation and a child process whose every failure must end waiting hours; structured
concurrency with `Resource` and `race` states those rules directly. Rejected: direct style on virtual threads (the
same rules become hand-written try/finally and interrupt handling), ZIO (no gain here, smaller pool of readers),
Akka/Pekko (an actor system for one queue loop). Rule in `tool`: no bare `.start`; every fibre is supervised or
raced, and all blocking I/O (process, tar, JaCoCo, JDBC) runs on the blocking pool.

`engine` uses plain JDK threads and no effect system. It shares a JVM with handler code, must start fast, and its
concurrency is one bounded queue and N lanes.

Tests: munit, munit-cats-effect, Testcontainers. Pages: React 19, TypeScript (strict), Vite, TanStack Query, React
Router, Motion, zod, Vitest, Playwright.

## 3. The export

One Parquet row is one run.

| Column | Type | Read by speed test | Notes |
|---|---|---|---|
| `run_id` | string | yes | the only recorded value the tool stores |
| `task_type` | string | yes | which handler produced the run |
| `state` | string | yes | the final state production recorded |
| `recorded_at` | timestamp (ms, UTC) | yes | decides the hour |
| `member_id`, `member_name`, `member_email` | string | no | personal |
| `note` | string | no | free text |
| `input` | binary, JSON | yes | the task input |
| `calls` | binary, JSON array | yes | `[{service, operation, request, response}]` in production order |
| `output` | binary, JSON | yes | what production wrote |

- Hour folder `<prefix>-<yyyyMMdd>-<HH>/`, Asia/Bangkok. Names starting with `_` or `.` are not data. Files in name
  order, row groups of up to about 25,000 runs.
- `recording.RunReader` opens a file through a Parquet `InputFile` backed by ranged S3 GETs
  (`ParquetFileReader.open(InputFile, ParquetReadOptions)`), never a Hadoop `FileSystem`. It fetches one row group at
  a time, when the first run of it is asked for, and holds that one in memory. It yields batches of up to 128 runs as
  they are decoded; no batch spans two row groups, and nothing is read after the first failure. It can start at a row
  inside a row group and read a given count. Compression is ZSTD, decoded by our own codec. parquet-java cannot be
  used without Hadoop classes: `hadoop-common` and `hadoop-mapreduce-client-core` are on the class path with every
  transitive dependency excluded. The build check `noHadoopFileSystems` fails when `hadoop-aws`, `hadoop-hdfs` or
  any other `hadoop-mapreduce` library reaches a class path of any module.
- A data file is read when it holds the seven read columns with their names, primitive types and, for `recorded_at`,
  the millisecond unit. A column may be declared required or optional: many writers declare every column optional.
  A null in `run_id`, `task_type`, `state` or `recorded_at` makes the file unreadable; a null in `input`, `calls` or
  `output` is a run with `missing data` (section 5).
- A file is listed with its ETag, and every read of it carries `If-Match` with that ETag. A file that was replaced or
  removed since it was listed fails as a transport failure, so the hour is listed again at its next attempt and is
  never read half from one file and half from another.
- Parquet footers hold each column's smallest and largest value and every reader fetches the footer, so the writer
  turns statistics off for the personal columns.
- `recording` has no write or delete call. Writing Parquet lives in `mock-data`. The build check `noBucketWrites`
  fails when a class of `tool` or `engine`, or of a module either runs with, names `PutObject`, `DeleteObject` or a
  multipart upload, and the tool's bucket user is read-only. This check and `noHadoopFileSystems` run with the tests
  and before `./gradlew stage`, as every class-path check does (section 2, "Build checks").
- A missing folder or one with no data file fails the hour as `no export`, not retried. A file that is not the
  Parquet of the table above fails it as `unreadable export`, not retried. A bucket that does not answer, not in
  time, or with an error is `bucket unreachable`: the hour goes back to the queue and no attempt is spent
  (section 7, "Attempts").
- An hour is replayed with the files that are there when it is listed. The tool has no sign that the export of an
  hour is complete (section 14, "What the tool leaves to its deployment").
- Warehouse table `task_runs`: the same columns, `input`/`calls`/`output` as `LONGBLOB` (never `JSON`, which rewrites
  documents), strings `utf8mb4`, plus `hour CHAR(10)` (indexed) written from the same `Hour` value as the folder.

## 4. The adapter

`docs/adapter.md` is the full text: the contract, the kit, call matching, paths, rules and the coverage scope. This
section holds what the design of the tool rests on.

- **The contract is Java.** `adapter-api` holds `ReplayAdapter` and `RecordedCalls` (`docs/adapter.md`, "The Java
  contract"). A handler in any Scala version, Java or Kotlin can implement it, and the replay JVM shares nothing with
  the handler but this jar. A Scala 2.13 handler writes its adapter with the kit, which implements the contract for
  it. An adapter is one public class with a no-argument constructor per handler, registered in
  `META-INF/services/replay.adapter.ReplayAdapter`.
- **Thread safety**: the engine makes one adapter instance per lane and a new one after a timeout. An instance replays
  one run at a time. Anything static is shared by all lanes and must be immutable or thread-safe. `replay` must be a
  function of its arguments: no state may carry from one run to the next. A `RecordedCalls` belongs to one run, is
  thread-safe, and refuses calls after the run ended or timed out.
- **Class loading**: the engine and its libraries are on the application loader. The image's class path, in manifest
  order and without test jars, is a `URLClassLoader` whose parent delegates `replay.adapter.*` to the engine's loader
  and everything else to the platform loader. An `adapter-api` copy inside the image is therefore ignored. Lane
  threads and `describe` set the context class loader to the image loader. A lane sets it again, and clears an
  interrupt that handler code left on the thread, before it makes an adapter and after every run it ends.

  ```mermaid
  flowchart TB
    subgraph engineside["engine side"]
      app["application loader: engine, image-adapters, protocol, recording, domain, adapter-api"]
      platform["platform loader: the JDK"]
    end
    subgraph imageside["image side"]
      image["image loader, a URLClassLoader: handler jars, the adapter, kit, the handler's Scala and JSON libraries"]
      parent["parent of the image loader: ContractAndJdk"]
    end
    image -- "asks its parent first" --> parent
    parent -- "replay.adapter.* only" --> app
    parent -- "every other class" --> platform
    app -- "parent" --> platform
  ```

  Notice: one arrow crosses from the image side to the engine's classes, and it carries `replay.adapter.*` alone.
  The kit is on the image side, so the engine never loads a `replay.kit` class.
- **Call matching** is by what was asked, not by order, as long as every request equals a recorded one:
  `docs/adapter.md`, "Call matching". The mark of an `unrecorded call` is set before the exception is thrown and
  every later call of the run throws too, so a handler that catches cannot produce a Match. Only the run time limit
  goes before it: a handler that catches and tries again until the limit is a `timeout` (section 5).
- **Paths and generalising**: `docs/adapter.md`, "Paths", has the three forms of a path, the four kinds of a
  difference and the rule for a name; its "Known limits" says where that rule guesses wrong. A path is generalised
  before it is stored or shown. A handler name is written by hand and holds no recorded value, so it may be anything
  of the plain shape `[A-Za-z_][A-Za-z0-9_-]{0,63}`. A rule pattern may name only what is a name: a pattern with a
  part that looks like an id could never match a generalised path, and `Rule` refuses it when it is made. The rule
  for a name is written twice, `replay.adapter.Name` for adapters and `replay.domain.Name` for the tool, because
  `tool` must not depend on `adapter-api`; one shared list of names is run against both. Differences of a run are
  generalised, de-duplicated and sorted by path; at most 20 are kept, with the total count.
- **Rules**: `docs/adapter.md`, "Rules", has the four kinds. A rule's hit count is the number of runs in which it
  applied.
- **The kit**: `kit` is a library of the handler, not of the tool. Its jar is on the image's class path with the
  handler's jars and its Scala library, so it is loaded by the image loader, on the handler's side of the loader
  boundary; the engine's loader has no `replay.kit` class and delegates only `replay.adapter.*`. `HandlerReplay`
  implements `ReplayAdapter`, and that is all the engine, `describe` and the tool see of it: no frame, table or page
  knows whether an adapter was written with the kit. The kit keeps the adapter rules above: a fake is declared once
  per adapter instance and gives a client per run, and each run gets a run loop of its own that runs every task of a
  handler's `Future`s on the lane's thread in the order given, so the lane count cannot change what a run does. The
  kit ships no JSON library; the adapter hands it the handler's own. What cannot be derived is refused in the
  adapter's constructor, which `describe` reports as `adapter threw` with the class of the refusal. One method of a
  client trait can be written by hand (`HandWritten`) while the others stay derived and checked.
- **Description and versioning**: `image-build` runs the `describe` of `image-adapters` over the class path in CI, in
  its own JVM. It reads the class names registered in `META-INF/services/replay.adapter.ReplayAdapter` itself
  (`ServiceLoader` reports a class without a usable constructor in a message, not by name), loads each, and writes
  handler names, adapter classes and the adapter-api version into the image manifest. The pages list handlers from the
  manifest and never run image code. The build fails, naming the class, when there is no adapter, the class path does
  not state the contract version (`no replay-adapter-api jar on the class path`: a version that is guessed would let a
  tool that is too old replay the image), a registered class is not found or is not a `ReplayAdapter`, it has no public
  no-argument constructor, it threw while it was loaded, made or asked about itself, a handler name has not the plain
  shape of a name or is used twice, a rule pattern is invalid, a coverage scope is invalid or empty, or a scope matches
  no class. Of what an adapter threw only the class is kept, with the name of a class that was missing and the class
  behind an `ExceptionInInitializerError`. `adapter-api` only gains default methods and static factories. An image built
  against a newer adapter-api than the tool supports is refused at `POST /replays` (400) and again by the engine
  (`StartFailed`, not retried).

## 5. Verdicts and reasons

Checked in this order; the first that applies decides.

| Verdict | Reason kind | When | Detail |
|---|---|---|---|
| Couldn't replay | `out of scope` | the run's task type is not in `taskTypes()` | `task type` |
| Couldn't replay | `out of scope` | the run's recorded state is not in `states()` | `state` |
| Couldn't replay | `missing data` | `input`, `calls` or `output` is null, or `calls` or `output` is not JSON | the column |
| Couldn't replay | `bad input` | `input(..)` threw | `input` |
| Couldn't replay | `timeout` | the run exceeded its time limit | `REPLAY_RUN_TIME_LIMIT` |
| Couldn't replay | `unit failed` | the new output is not JSON | `output` |
| Couldn't replay | `unit failed` | the service or the operation of a call, recorded or asked, is not a name (`docs/adapter.md`, "Paths") | `call name` |
| Couldn't replay | `unit failed` | the adapter could not be made | `adapter` |
| Mismatch | `unrecorded call` | the new code made a call and no recorded call is left to answer it | `<service>.<operation>` |
| Mismatch | `new-path error` | `replay(..)` threw, or the handler's `Future` failed | the exception's class name |
| Mismatch | `difference` | a difference no approved rule explains | sorted generalised paths, first 3, then `+N more` |
| Expected mismatch | `approved rules` | every difference is accepted by an approved `expected` rule | the rule patterns, sorted |
| Match | | no difference left | |

`bad input`, `timeout` and `unit failed` are replay errors. Error share = their runs / all runs.
`timeout` is the one verdict that depends on load; its default limit is far above a normal run and the clock starts
when the lane calls the adapter. It is checked before `unrecorded call`: a run whose handler catches the exception of
an unrecorded call and tries again until the limit is a `timeout`.

## 6. Replaying an hour

```mermaid
sequenceDiagram
  participant T as tool instance
  participant Q as queue (Postgres)
  participant J as replay JVM (engine)
  participant L as lane
  participant A as adapter
  participant C as recorded calls of the run
  participant B as bucket
  Note over T,J: the JVM was started and said Ready when the instance bound to the replay
  T->>Q: claim the next hour
  Q-->>T: the attempt (replay, hour, number)
  T->>J: StartHour
  J->>B: list the hour folder, read each file's footer
  J-->>T: Progress with the hour's total
  loop each row group
    J->>B: ranged GET of one row group
    J->>L: batches of up to 128 runs
    loop each run
      L->>A: input, then replay
      A->>C: answer(service, operation, request)
      C-->>A: the recorded response
      A-->>L: the new output
      L-->>J: verdict, reason, differences
    end
    J-->>T: Progress
  end
  J-->>T: NonMatchRuns, Coverage, then HourDone
  T->>Q: save the hour in one transaction
```

Notice: only the replay JVM reads the bucket and only the tool writes to Postgres. The adapter's calls are answered
from the recording inside the JVM and never leave it.

### Protocol v1

Length-prefixed JSON frames (4-byte length, at most 8 MiB) on a Unix domain socket. The tool listens on a socket in a
private directory and passes its path as an argument. The JVM's stdout and stderr go to the null device: handler code
may print recorded values, and HotSpot may print to fd 1. Lanes and coverage are JVM arguments, fixed per replay: the
lanes are the `REPLAY_LANES` of the instance that started the replay, stored in `replay.lanes`.

| Direction | Frame | |
|---|---|---|
| J→T | `Ready(protocol, adapterApi)` | first frame, under a deadline. Another protocol version fails the hours as not retryable, with a message naming both versions |
| J→T | `StartFailed(failure, fault)` | the adapter could not be loaded or the adapter-api is unsupported: every hour of the replay fails, not retried. `fault`, when the image or its adapter is why, is the fixed word, the adapter's class and the class of what it threw; the supervisor logs it once |
| T→J | `StartHour(attempt, runTimeLimit, maxNonMatchRuns)` | the attempt names the hour; several attempts may be in flight |
| J→T | `Progress(attempt, runsDone, runsTotal)` | when the hour's runs are counted, before any is read; then every 5,000 runs replayed; and about once a second whatever happens, as the liveness signal |
| J→T | `NonMatchRuns(attempt, runs)` | at the end of the hour, in position order, chunked under the frame limit. A frame with a path whose call is not a name is malformed: the engine makes no such path |
| J→T | `Coverage(attempt, chunk)` | at the end of the hour, before `HourDone`: the coverage data, chunked under the frame limit. None when the hour recorded no coverage |
| J→T | `HourDone(attempt, counts, groups, ruleHits, coverageChunks, timings)` | `coverageChunks` is the number of `Coverage` frames sent for the attempt |
| J→T | `HourFailed(attempt, failure, exception)` | a fixed word, and the class of what was thrown when an exception is why. The tool, not the word, decides whether the hour is tried again (section 7, "Attempts") |
| T→J | `CancelHour(attempt)` → J→T `HourCancelled(attempt)` | the slot is free only after the acknowledgement |
| T→J | `Shutdown` | the engine halts |
| J→T | `EngineFailed(thread, exception)` | the last frame of an engine that ends because an exception ended one of its threads: the engine's name for the thread and the class of what was thrown. It may come in place of `Ready`. The tool logs it at ERROR |

Frames for an attempt the supervisor no longer tracks are dropped.

### Engine

- **Lanes** are threads, each with its own adapter instance, warmed before the first timed run. All attempts in
  flight feed one bounded work queue (2 × lanes batches); a reader thread per attempt reads batches of up to 128 runs,
  hands each over as soon as it is decoded, and blocks when the queue is full. Lanes decode JSON themselves, so the
  reader is not the bottleneck and memory is one row group per attempt in flight. Readers hand over in start order, one
  reader at a time, so the earlier hour is fed whole before the later one. With one lane it therefore also finishes
  first; with more, the lanes replay an hour's last batches beside the next hour's first, and a short later hour can
  end before it.
- **Determinism**: every run carries its position. Counts, groups and rule hits are sums. The kept non-Match runs are
  the first `maxNonMatchRuns` by position, held in a bounded heap. An hour keeps its 500 largest groups by runs, ties
  by first position; the rest count into one group per reason kind with detail `other`. 1 lane and 64 lanes give the
  same counts, groups, rule hits and non-Match list.
- **Time limit**: each run has an atomic state. The watchdog and the lane race to set it; only the winner records the
  result. On timeout the run's `RecordedCalls` is closed, the thread is interrupted and abandoned, and the lane gets a
  new thread and a new adapter instance. When live abandoned threads exceed the lane count the engine fails the
  attempts in flight as `lanes exhausted` and halts. Every hour that JVM held goes back to the queue to be replayed
  alone (`solo`), as after a lost JVM, and the next claim gets a clean JVM.
- **Nothing hangs**: an hour counts the batches its reader fed and the batches the lanes finished, and is done when
  the reader has nothing more and the two counts are equal. A batch that cannot be read fails the hour. An uncaught
  exception on any engine thread sends `EngineFailed` as the last frame and halts the JVM, so no hour waits for runs
  that will not come. The JVM runs with `-XX:+ExitOnOutOfMemoryError`. The S3 client has connect, read and total
  timeouts. End of stream or a failed write on the socket halts the JVM, so an orphan never outlives its tool.
- **Exit status** says how a replay JVM ended: 0 the tool asked for it, 1 an exception ended an engine thread, 3 the
  heap ran out, 4 the lanes ran out, 5 the tool closed the connection or sent what is not a frame. The tool logs it
  and stores it as the failure of the attempts the JVM held (`exited 137` is a container over its memory).

### Supervisor

One `Resource`: frame reader, frame writer, stall watchdog and process exit are raced. Whichever ends first fails
every attempt in flight as `jvm lost`, with how it was lost (`exited <code>`, `socket closed`, `unreadable frame`,
`stalled`, `write failed`, `not ready`, `cancel not acknowledged`), and the finalizer kills the process (which
unblocks the reads) and then closes the socket. An attempt still in flight when the tool itself stops the JVM ends at
once as lost with `stopped`, whatever exit code follows. The stall watchdog is for the JVM as a whole: the JVM is
lost when no attempt in flight has advanced (any change of its `Progress`) within two run time limits plus
`REPLAY_JVM_READ_DEADLINE`. Two, because a lane's first run is replayed twice and the first time is not reported.
One attempt alone may stand still for longer, because readers hand over in start order and a later hour waits for an
earlier one. An attempt does not advance while the JVM waits for the bucket, so the settings refuse a
`BUCKET_CALL_TIMEOUT` that is not shorter than the run time limit and the read deadline together. Every wait has a
deadline: `Ready`, `HourCancelled` (also when the caller of the cancel gave up), process exit after `Shutdown` (then
`destroyForcibly`).

An hour asked of a JVM that was already lost ends as not started, which is not the hour's fault (section 7,
"Attempts").

The command line and the environment of the replay JVM are `replay.protocol.EngineCommand`, which the engine's `Main`
reads them by: `replay <socket> <image folder> <handler> <lanes>`, and the bucket in ten `BUCKET_*` variables with
its timeouts in whole milliseconds.

## 7. Queue, leases, finalize

Postgres is the only queue. Every transition is derived from rows and checked by every instance's poll, so no
transition depends on a particular instance staying alive.

**States of an hour** (`HourStatus`, `replay_hour.status`).

```mermaid
stateDiagram-v2
  [*] --> queued: the replay is started
  queued --> running: claimed as a new attempt
  running --> finished: saved
  running --> queued: not replayed or released, or a counted failure with attempts left
  running --> failed: a failure that will not pass, or attempts exhausted
  queued --> failed: the replay cannot be replayed at all, or an outage outlasted QUEUE_OUTAGE_LIMIT
  queued --> stopped: Stop
  running --> stopped: Stop
  finished --> [*]
  failed --> [*]
  stopped --> [*]
```

Notice: `running` is the only state with a holder, and the one way back to `queued` is the end of an attempt. Which
endings count against the hour is in "Attempts" below.

**States of a replay** (`ReplayStatus`, `replay.status`).

```mermaid
stateDiagram-v2
  [*] --> queued: POST /replays
  queued --> running: its first hour is claimed
  running --> finalizing: every hour has ended and finalize is claimed
  finalizing --> done: report stored, at least one hour finished
  finalizing --> failed: no hour finished, or finalize given up after 3 attempts
  queued --> stopped: Stop
  running --> stopped: Stop
  done --> [*]
  failed --> [*]
  stopped --> [*]
```

Notice: a stopped replay is still finalized and keeps the status `stopped`. `replay.finished_at`, not the status,
says that nothing more will happen to a replay.

**Binding.** An instance is bound to one replay while it holds any of its hours, and claims only that replay's hours.
Before each claim it checks whether an older replay has claimable hours; if so it claims nothing more, lets its hours
end, and rebinds. Only an instance holding nothing picks a replay (oldest first) and starts the replay JVM for it.

**Lease.** The right of a holder to an hour, a finalize or a speed test is stored as the time by which the holder
promised to renew it (`lease_until`, `finalize_lease_until`): now plus the holder's own `QUEUE_LEASE`, on the
database's clock. Everybody else compares that time with `now()`, so two instances with different settings agree on
when a lease ends.

**Claim.** `UPDATE … WHERE (replay_id, hour) IN (SELECT … FOR UPDATE SKIP LOCKED)` sets holder (the instance UUID),
`lease_until` and a new attempt number, and inserts the `hour_attempt` row. An instance keeps up to
`REPLAY_HOURS_IN_FLIGHT` (default 2) hours; it claims the next when the unread remainder of those it holds falls
under one row group, so two instances share a replay's hours. Every claim locks the replay's row first, as Stop and
the failure of a whole replay do, so the three cannot deadlock and no hour is claimed halfway through a Stop. A
queued hour with a `not_before` in the future (see Attempts) is not there to claim.

```mermaid
sequenceDiagram
  participant A as instance A
  participant P as Postgres
  participant B as instance B
  A->>P: claim, sets holder A, lease_until, attempt 1
  loop every QUEUE_HEARTBEAT
    A->>P: heartbeat names attempt 1
    P-->>A: attempt 1 renewed
  end
  Note over A: A dies or stalls for longer than QUEUE_LEASE
  B->>P: reaper at its poll, finds lease_until in the past
  P-->>B: the hour is queued again, attempt 1 ended as lease lost
  B->>P: claim, sets holder B, attempt 2
  opt A was only slow
    A->>P: heartbeat names attempt 1
    P-->>A: nothing renewed, so A cancels attempt 1 in its JVM
    A->>P: a save of attempt 1 that was already under way
    P-->>A: no row with holder A and attempt 1, nothing is written
  end
```

Notice: the reaper runs on every instance, so B needs nothing from A. Holder and attempt number are the fence that
keeps a late write of A out. B reaps only when it has itself had the database for a whole lease (see Reaper).

**Heartbeat.** One statement per instance on its own connection, outside the pool, every `QUEUE_HEARTBEAT`
(at most lease / 3). Connecting, the statement and the wait for the server's answer each end within one heartbeat.
It writes the instance's row in `instance` (the heartbeat is the only writer of that table; health only reads it),
renews each attempt the instance names whose hour it still holds in a replay that is still `running`, writes
`runs_done`/`runs_total`, and returns the attempts it still holds. It beats at a fixed rate: a slow heartbeat does
not make the next one late. An hour whose row is locked right now, which is mostly its own save, is returned as held
and not renewed: waiting for the lock would hold up the renewal of every other hour, and the reaper passes over a
locked row too. An hour the database says the instance holds and the instance does not name (a claim whose answer was
lost) is left to expire. An attempt that is named and not returned has lost its lease or was stopped: it is cancelled
in the JVM at once. The instance removes its row when it shuts down.

**Attempts.** Each attempt ends with a cause (`hour_attempt.cause`) and, when something failed, a failure word
(`hour_attempt.failure`). A cause that counts uses up one of the hour's `REPLAY_HOUR_ATTEMPTS` (default 3); at the
limit the hour is `failed` with `attempts exhausted`.

| Cause | The attempt ended because | Counts | The hour then |
|---|---|---|---|
| `saved` | the hour was replayed and stored | no | `finished` |
| `hour failed` | the engine could not replay the hour, or the replay cannot be replayed at all | yes | `failed` at once for `no export`, `unreadable export`, `protocol mismatch`, `adapter not loaded`, `adapter-api unsupported` and an image that will never be had; back to the queue for `lanes exhausted`, after a pause and `solo` |
| `not replayed` | nothing of the hour was replayed, and that is not the hour's fault: `bucket unreachable`, `image unavailable` for now, `replay JVM not started`, or a replay JVM that was lost before it was asked for the hour (the failure says how) | no | back to the queue, claimable at once by any instance |
| `not saved` | the hour was replayed and the database refused what it gave | yes | back to the queue after a pause |
| `jvm lost` | the replay JVM died, hung or could not be read after it was asked for the hour; the failure says how (`exited 137`, `stalled`) | yes | back to the queue after a pause, `solo` |
| `lease lost` | the holder stopped renewing and the reaper took the hour back | yes | back to the queue at once: the lease it waited out was its pause |
| `released` | the instance shut down and gave the hour back | no | back to the queue at once, so a rolling deploy spends no attempt |
| `stopped` | Stop | no | `stopped` |

- **The pause of an hour.** After a counted failure of its own the hour is not claimed again at once:
  `replay_hour.not_before` is now plus `QUEUE_RETRY_PAUSE` (default 30 s) times the hour's failed attempts.
  `claim_millis` of an attempt runs from the end of the attempt before it, so it includes the pause.
- **Solo.** After `jvm lost` or `lanes exhausted` an hour is marked `solo` and is replayed alone in its JVM, so a
  poison hour cannot use up its neighbours' attempts. A JVM lost before the hour's first `Progress` still counts
  against the hour, because the hour's files may be why.
- **The back-off of an instance.** What kept an instance from replaying one hour (a registry or a bucket that does
  not answer, no memory for a replay JVM) keeps it from replaying the next. After an attempt that got nothing
  replayed (`bucket unreachable`, an hour that could not be started, a replay JVM lost before it had counted the
  hour's runs) the instance claims nothing for `QUEUE_RETRY_PAUSE` times the number of such attempts in a row, at
  most 4 times, and logs the length of the pause as a warning. An attempt that ends any other way, a Stop aside, ends
  the back-off. The hour itself has no pause unless the failure counted against it, so a healthy instance replays it
  meanwhile, and one failing instance spends no hour's attempts on a registry or a bucket. `/readiness` does not fail
  while an instance backs off: a registry outage would otherwise take the pages of every instance away.
- **An outage has an end.** When attempts at a replay's hours have ended `not replayed` for longer than
  `QUEUE_OUTAGE_LIMIT` (default 1 h), with none in between that ended another way (`released` aside) and no hour of
  the replay running with its runs counted, every hour of the replay that has not ended fails with the word of the
  outage:
  `bucket unreachable`, `image unavailable` or `replay JVM not started`.
- **Writing an ending.** Every ending is written under the fence (holder, attempt number, status `running`) and
  answers whether it was written; one that was not is logged once as `lease lost or replay stopped, nothing written`.
  The fence makes it safe to write an ending again, so while the database fails in a way that may pass (connection
  lost, transaction rolled back, out of resources, statement or lock timeout, server stopping) an ending is written
  up to 5 times, with pauses of one poll, two, three and four. A save that the database refuses for good, or still
  refuses after that, ends the attempt as `not saved`; if the database takes nothing at all, the hour is left to its
  lease. Only a release at
  shutdown is written once: the lease gives the hour back too.

**Reaper.** Each poll: an hour with a `lease_until` in the past returns to `queued`, or becomes `failed`
(`attempts exhausted`) at the limit, and the row of an instance that stopped renewing is removed. A replay whose
hours have all ended becomes claimable for finalize. An instance judges the leases of others only after it has had
the database for one whole `QUEUE_LEASE` without a failed step: after a database outage every lease has run out, also
those of holders that are alive and renew at their next heartbeat, and whoever reaped first would take their hours.

**Worker.** One loop per instance (`replay.tool.worker`), a pure decision (`NextStep`) and a thin shell:

- Holding nothing, it claims the oldest replay's next hour and binds to that replay: the image out of the cache, held
  for as long as the JVM runs on it; the description (always, so the report has its rules); the agent option when
  coverage is on; the replay JVM. An image that cannot be had ends the hour as `image unavailable`: `not replayed`
  and back to the queue when asking again may give it (the registry is unreachable or answers 5xx, 408 or 429, or
  this instance could not read, unpack or store a layer), and every remaining hour of the replay `failed` when it
  never will (no such image, not a replay image, a manifest that does not read, digest mismatch, unsafe entry, an
  image over the size limit).
- It claims the next hour of its replay while it holds fewer than `REPLAY_HOURS_IN_FLIGHT`, none of them solo, and
  less than one row group (25,000 runs) of what it holds is unread, by the `Progress` totals. An hour the JVM has
  answered for and that is only being saved is not held. The loop looks at every `QUEUE_POLL`, and at once whenever
  the JVM says something new of an hour whose total it has given, when it answers for an hour, and when an hour
  leaves the instance's hands. The next hour is therefore in the JVM before the lanes run out of the one before.
- A round of claims stops after an hour that could not be started, and an instance that backs off claims nothing
  (Attempts), so one failing start does not spend the other hours' attempts.
- Each attempt ends in the queue the way it ended in the JVM (the table of Attempts): saved; `hour failed` or
  `not replayed` with the engine's word; `jvm lost` (the JVM is stopped once its hours have ended, and a new one is
  started for the next claim); or, for a JVM that cannot replay the replay at all, every remaining hour fails: at
  once for `StartFailed`, hour by hour in the same ended JVM for a protocol mismatch. No second JVM is started for
  either.
- A Stop that arrives while the replay JVM is still starting takes the hour out of the instance's hands; the attempt
  is cancelled in the JVM as soon as that is up.
- When the queue has no hour for it, it stops its JVM and lets the image go.
- The reaper runs on every poll, on every instance, and so does one step of finalize or, when no replay is to be
  finalized, of cleanup.
- On SIGTERM: stop claiming, cancel the hours in the JVM, release them, stop the JVM, remove the instance row, then
  close the server and the pools. An hour whose JVM had already answered is still saved.
- The loops that keep and take back leases, the heartbeat and the reaper, mark every turn, whether its step
  succeeded or failed. `/liveness` answers 503 when one of them has not turned for 10 minutes: every step has a
  timeout of its own long before that, so such a loop is stuck for good and only a new process helps. The loop that
  claims is not watched, because pulling an image takes as long as it takes.
- The pool's connections have a socket timeout of the statement timeout plus 5 s and TCP keep-alive, so a database
  that goes silent ends a statement and does not hold a loop.

**Saving an hour** is one transaction. Its first statement locks the hour row `WHERE holder = me AND attempt = n AND
status = 'running'`; no row means nothing is written. Then groups, non-Match runs (plain batched inserts keyed by
position, so a conflict is an error and not a merge), counts, rule hits, coverage and the status. An hour is counted
exactly once whatever happened to leases.

**Finalize** is claimed like an hour: a replay with no queued or running hour and no report, with a lease and at most
3 attempts; after that the replay ends `failed` with the word `finalize failed`, and the per-hour counts stay visible.
A replay that was stopped stays `stopped` and carries the same word. Status changes are
`UPDATE … WHERE status = :from`; a write that changes no row has lost and is dropped. The replay ends `done` when at
least one hour finished, `failed` when none did. A build that takes longer than 30 minutes, many times what the
largest replay measured takes, is a failed attempt, and its lease is not renewed after that: a build that hangs does
not hold its replay for ever.

**Stop** is one transaction from any instance: the replay becomes `stopped`, its queued and running hours become
`stopped`. It locks the replay's row first, like a claim. A running hour's holder sees it at its next heartbeat and
cancels it; a dead holder needs no cooperation. A stopped hour and its attempt end no earlier than the claim. A
stopped replay still gets a report of the hours that finished. Stop of a replay that is already stopped changes
nothing and answers 204. Stop after all hours ended returns 409.

**Report memory.** Totals are sums over `replay_hour`, exact for every run. Group counts are sums over `hour_group`:
a reason that one hour kept among its 500 largest groups and another hour folded into `other` shows the runs of the
hours that kept it, and the rest are in `other`. The stored non-Match runs are read one hour at a time, only to fill
each group's first N examples and one example difference list, and reading stops when every group is full. A report
holds at most 200 groups; the rest count into one group with detail `other`.

**Cleanup.** The stored non-Match runs and the execution data of a replay are read by finalize alone and are by far
the most of what a replay stores. Once the replay has ended (`replay.finished_at`) they are deleted, an hour at a
time so that no statement comes near the statement timeout, and `replay.inputs_deleted` is set. With
`REPLAY_KEEP_FOR` set, an ended replay older than that is deleted whole, with its hours, attempts and groups, and
with the kept sources and the cached descriptions of its image when no other replay names that image. Without it,
replays are kept for ever. Rows of `speed_test` are never deleted.

**Rolling deploy.** Migrations are additive within a release: new columns are nullable or defaulted; no rename, drop
or type change. Every statement names its columns. Flyway ignores future migrations, so an older instance can restart
on a newer schema. Each migration sets `lock_timeout`. JSON decoders ignore unknown fields. A new fixed word is not a
field: an instance of the version before fails on a row, a report or a frame that holds a word it does not know. A
new word therefore takes two releases, the first of which can read it and the second of which writes it, and the
schema has no `CHECK` on the sets of words that grow (causes, failures, reason kinds). Proven by
`RollingDeploySpec`, which adds a nullable and a defaulted column to every table and runs on that schema every
suite of statements a package writes itself: queue, replays, report, coverage with the description cache, speed test
and health. The schema is one migration, `V1__replays.sql`; a change to it is a new file under these rules.

**Tables.** Nine, all made by `V1__replays.sql`. The diagram shows the keys and the columns the queue turns on.

```mermaid
erDiagram
  replay ||--o{ replay_hour : "has one per hour"
  replay_hour ||--o{ hour_attempt : "is tried in"
  replay_hour ||--o{ hour_group : "counts runs in"
  replay_hour ||--o{ non_match_run : "keeps the first"
  replay {
    uuid id PK
    text status
    timestamptz finished_at
    uuid finalize_holder
    timestamptz finalize_lease_until
    jsonb report
    boolean inputs_deleted
  }
  replay_hour {
    uuid replay_id PK, FK
    text hour PK
    text status
    uuid holder
    timestamptz lease_until
    integer attempt
    integer failed_attempts
    boolean solo
    timestamptz not_before
  }
  hour_attempt {
    uuid replay_id PK, FK
    text hour PK, FK
    integer number PK
    uuid instance
    text cause
    text failure
  }
  hour_group {
    uuid replay_id PK, FK
    text hour PK, FK
    integer seq PK
  }
  non_match_run {
    uuid replay_id PK, FK
    text hour PK, FK
    integer position_file PK
    bigint position_row PK
    text run_id
  }
  image_source {
    text image_digest PK
    text path PK
  }
  handler_description {
    text image_digest PK
    text handler PK
  }
  speed_test {
    uuid id PK
    timestamptz lease_until
  }
  instance {
    uuid id PK
    timestamptz lease_until
  }
```

Notice: everything a replay stores hangs off `replay` and goes with it (`ON DELETE CASCADE`). The four tables
without a line have no foreign key: an image digest, a holder and an instance id are plain values. Every lease is a
`lease_until`.

### When an hour or a replay does not move

Where to look, nearest first:

1. The Hours tab, or `GET /replays/{id}`: each hour's status, the number of its latest attempt and, for a failed
   hour, the failure word.
2. `GET /replays/{id}/timings`: every attempt of every hour with its instance, its cause, its failure and where its
   time went.
3. The Service page, or `GET /service/readiness`: whether the database, the registry and the bucket answer, and the
   queue (`workers`, `busy`, `waiting`).
4. The tool's log. It holds ids, hours, fixed words and class names. The replay JVM's own output is discarded
   (section 6), so what the engine has to say is in the tool's log too.
5. The tables. Holder, lease, pause, `solo` and the failed attempts of an hour are not in the API:

   ```sql
   SELECT hour, status, failure, holder, lease_until, attempt, failed_attempts, solo, not_before
   FROM replay_hour
   WHERE replay_id = '<id>' AND status IN ('queued', 'running')
   ORDER BY hour;

   SELECT id, hours_in_flight, lease_until FROM instance;

   SELECT status, finished_at, finalize_holder, finalize_lease_until, finalize_attempts FROM replay WHERE id = '<id>';
   ```

| What shows | Why | What ends it |
|---|---|---|
| A replay stays `queued` at a position above 1 | Replays are claimed oldest first, and every instance is bound to an older replay | The older replays ending, or a Stop of one |
| A replay is `queued` at position 1 and no hour is claimed | No instance is alive (`workers` is 0, `instance` is empty), or every instance backs off (log: `claims nothing for … ms`) | An instance that starts; the registry or the bucket answering again |
| One hour stays `queued` while others are replayed | Its `not_before` is in the future after a failed attempt, or it is `solo` and every instance holds other hours | The pause running out; an instance that holds nothing claims a solo hour |
| An hour goes back to `queued` again and again, its attempts ending `not replayed` | The bucket or the registry does not answer, or no replay JVM comes up on that instance; the attempt's failure says which | The dependency coming back. After `QUEUE_OUTAGE_LIMIT` every open hour of the replay fails |
| An hour is `running` and its `runsDone` does not move | A run hangs, or the replay JVM waits for the bucket | By itself: the run is a `timeout` at `REPLAY_RUN_TIME_LIMIT`, an S3 call ends at `BUCKET_CALL_TIMEOUT`, and a JVM that stands still is `jvm lost` (`stalled`) after two run time limits and the read deadline |
| An hour is `running` under a holder that is not in `instance` | The instance died; `lease_until` is in the past or soon will be | The reaper of any instance, at its next poll after the lease ran out. An instance that has just started, or has just had the database back, waits one whole lease first |
| Every hour has ended and the replay has no `finishedAt` | The report is being built, or building it fails (log: `finalize attempt n of 3 failed`) | The report, or `finalize failed` after the third attempt and its lease |
| `/liveness` answers 503 | The heartbeat or the reaper loop of the instance has not turned for 10 minutes | A new process; its hours go back through their leases |
| An instance does not start | A setting is wrong (one line per variable on stderr), or Flyway refuses a database made by another `V1__replays.sql` | The setting; for the playground, `make reset` |

What each failure word means for the hour, and what to do about it:

| Failure | Tried again | What to do |
|---|---|---|
| `no export` | no | The bucket has no folder or no data file for the hour: check `BUCKET_PREFIX` and the hour, and replay again when the export is there |
| `unreadable export` | no | A data file is not the Parquet of section 3. The log line of the hour ends with the class of what the reader threw |
| `bucket unreachable` | yes, and no attempt is spent | Endpoint, credentials and network of the bucket; the Service page shows whether the tool's own process reaches it |
| `lanes exhausted` | yes, alone | Runs of the hour pass the time limit and their threads do not end. Look at the `timeout` group of the report and at what the handler waits for |
| `image unavailable` | yes while the registry may still give the image, else no | The log says why (`no image: …`): an unreachable registry passes; an image that is gone, is no replay image or is larger than `IMAGE_CACHE_SIZE` does not |
| `replay JVM not started` | yes, and no attempt is spent | The instance could not start a JVM: memory of the container, `REPLAY_ENGINE_CLASS_PATH`, `REPLAY_JACOCO_AGENT`. The log has the class (`not started: …`) |
| `exited <code>` | yes; alone when the JVM had been asked for the hour | How the replay JVM ended: 1 an engine thread failed, and the log names it at ERROR; 3 its heap ran out, so raise `REPLAY_JVM_HEAP` or lower `REPLAY_LANES`; 4 the lanes ran out; 137 the container was over its memory (`docs/settings.md`, "The memory of an instance") |
| `stalled`, `not ready`, `socket closed`, `unreadable frame`, `write failed`, `cancel not acknowledged`, `stopped` | yes; alone when the JVM had been asked for the hour | The other ways a replay JVM is lost (section 6, "Supervisor"). `not ready` is a JVM that did not say `Ready` within `REPLAY_JVM_READY_DEADLINE` |
| `adapter not loaded` | no | The image's adapter cannot be loaded; the log names the fault and the class. Build the image again |
| `adapter-api unsupported` | no | The image was built against a newer contract than this tool has |
| `protocol mismatch` | no | The engine and the tool are of different versions. Both come from the tool's image, so the image is mixed |
| `attempts exhausted` | no | The hour used up `REPLAY_HOUR_ATTEMPTS`. The causes and failures of its attempts, in the timings, say why |

A replay's own failure is `no hour finished`, for which the hours say why, or `finalize failed`, for which the log
does.

## 8. Coverage

- **Description.** The tool runs the engine's `describe` in a short-lived JVM under a hard deadline, once per image
  digest and handler, and caches the description in Postgres. That JVM runs the adapter's code, so it has the
  data-safety flags of the replay JVM (section 14), a heap of 256 MB, a cleared environment, and its output goes to
  the null device. The cleared environment is no boundary: the JVM runs as the tool's own user, and adapter code can
  read what that user can (section 14, "What the tool leaves to its deployment"). What it writes as its description
  is read up to 4 MiB; more is `describe failed`. Its faults, fixed words and class names, are logged. Scope entries
  must match `[A-Za-z0-9_.$*?]+` and the scope must not be empty; otherwise the replay runs without the agent and the
  report carries one warning.
- **Agent.** `includes` from the scope; `excludes` `*Spec:*Spec$*:*Test:*Test$*`, the classes a macro wrote
  (`*$anon$lazy$macro$*`: shapeless makes them where circe derives a codec) and the adapter class with its nested
  classes; `output=none`. The fixed excludes are defined once, in `replay.domain.CoverageScope.measuredFor`, for the
  engine's `describe`, the agent and the analysis. If the JVM dies before `Ready` with the agent on, it is started once
  more without it and the report carries the warning.
- **An hour without data.** A finished hour of a replay with coverage on that recorded no data is saved with the
  report warning that says why (`replay_hour.coverage_failure`): `coverage scope unusable`, `describe failed`,
  `coverage agent failed`, or `not every hour finished with coverage data` when the agent ran and gave nothing.
- **Exact per replay.** At the end of each hour the engine reads the agent's execution data **without reset**. Data
  accumulates per JVM and a JVM is bound to one replay, so the union of all hours from all instances is what the
  replay ran. Per-hour data is an approximation and is never shown as exact.
- **Measured** only when every hour of the replay finished and recorded data. Otherwise "not measured" with one
  warning.
- **Analysis** at finalize: the instance gets the image through the cache like any other user, merges the hours' data
  and analyses the scope's classes from the non-test jars with the same excludes. The jars are read in class-path
  order and a class is taken from the first jar that holds it, as the class loader of a replay takes it. Lines per
  file, and gaps as ranges of lines next to each other that did not fully run, which is what the source view marks,
  line by line.
- **Generated methods.** scalac writes `copy`, `equals`, `hashCode`, `toString`, the `product...` methods and the
  accessors of the parameters into a case class, `apply` and `unapply` into its companion, and `writeReplace` or
  `readResolve` into an object, all on lines the author wrote for another purpose. Most of them never run, and JaCoCo
  would call those lines partly covered. They are left out: the status of a line is that of the methods that remain, a
  line with none has no status, and the counts follow. The constructor remains, so the declaration of a case class is
  missed when none was made. A case class that extends `AnyVal` is the exception: its constructor, and its methods that
  only call the code in the companion, run where a value is boxed, so they are left out and the companion's code counts.
  `GeneratedMethods` alone holds the rule. It goes by the name of a method together with the line it starts on and its
  place in the class file, so a `toString` or an `apply` the author wrote is measured. Rejected: the names alone, which
  would hide those. Its limit: a `copy`, a `productPrefix`, or an `apply` or `unapply` of the companion that the author
  wrote on the very line that declares the case class is taken for generated. The rule fits the class files of Scala
  2.13 and 2.12; of a case class of Scala 3 nothing is left out. Other code of the compiler counts and can leave a line
  partly covered; [adapter.md](adapter.md), "Coverage", lists it.
- **Source text.** The manifest lists source roots. A measured file is `<root>/<package path>/<file name>`. Coverage
  names a file by its package and file name alone, so a file that is under several roots with different content is
  not kept (`in several source roots`); identical copies are one file. Skipped and counted by fixed reason:
  `not under sources`, `in several source roots`, `not utf-8`, `over 512 KB`, `line over 4096`,
  `looks like a credential` (PEM header, AWS key id, `password|secret|token|api key` assignments). Sources are read
  50 files at a time, and text is stored in `image_source` keyed by image digest and path.
- **Coverage off**: no agent, the report says "Coverage off", "Replay again" turns it on.
- Any failure in coverage becomes the one coverage warning; the replay completes. Measuring (`ReplayCoverage`) may
  fail; the report builder alone holds the off-switch, the timeout and the handler that turns a failure into the
  warning.
- **Rules unknown.** The report takes its rules from the cached description. When the adapter never described itself
  to the tool, the report carries the warning `rules unknown` and lists no rule; the rules were applied all the same,
  in the replay JVM. That warning is not about coverage: it can stand beside a coverage warning, and in a report with
  coverage off.

## 9. Images

- Layers, each a gzip tar: (1) `manifest.json` alone: commit, `builtAt`, adapter-api version, handlers with adapter
  class, class path in order, test jars, source roots; (2) `sources/`; (3) `jars/`. `image-build` writes
  deterministic layers and pushes them with plain registry HTTP, no Docker daemon. It uploads a blob only when the
  registry does not hold it; a registry that keeps its blobs in another store answers that check with a redirect
  (302 or 307), which counts as held like a 200.
- Tags: the 40-hex commit and `PR-<n>`. A reference is a commit of 8 to 40 hex characters, `PR-<n>`, or a pin
  `<commit>@<digest>`. A whole commit is asked for as the tag it is. A shorter prefix is resolved through the tag
  list, which grows with every push: none is 404, several is 400 `ambiguous commit`. The replay stores the pin.
- What the registry holds under a reference and `image-build` did not make is 400 `not a replay image`: an image
  without the three layers, a first layer without a `manifest.json` that reads, or a manifest that names a jar
  outside the jars layer. A class path or test jar entry must be a normalised relative path below `jars/`; the
  manifest's codec refuses anything else, so the tool and the engine both refuse the image.
- `GET /images` lists `PR-*` tags, newest first by `builtAt` from layer 1, cached by digest: those of the 100 highest
  pull request numbers.
- Manifests, pages of tags and token answers are read into memory up to 4 MiB; a larger one is a malformed answer.
  A request waits at most 60 s for the registry in all, less than the pages wait for the tool, and then answers 502.
- Pull: every layer's digest is verified while streaming; tar entries that are links or leave the target folder are
  refused; unpack to a temporary folder, then rename into place. An image is refused, and not tried again, when the
  layers it states, or what comes out of them, are larger than `IMAGE_CACHE_SIZE`, or when it holds more than 200,000
  files and folders: a layer is compressed, so its size alone bounds nothing.
- Disk cache per instance, never shared. Over the size limit it removes the image used longest ago. Users (hours,
  describe, finalize) hold a reference; an image in use is never removed. When the disk does not take a new image,
  every image not in use is removed, because how much room is missing is not known, and the image is pulled once
  more; with nothing to remove the failure is one that may pass. A cached image that no longer reads on disk is
  dropped and pulled again once; while someone else uses it, it stays and the asker gets a failure that may pass.
- A registry that fails is logged once at WARN, with the kind of fault, where the failure becomes an answer.
- Credentials are optional on both sides, `REGISTRY_USER` and `REGISTRY_PASSWORD`: the tool reads with them and
  `image-build` pushes with them. Neither sends them unasked. A 401 from the registry is answered with Basic, or with
  a Bearer token from the token service the registry names, and what was earned is kept. `Authorization` goes only to
  the registry's own scheme, host and port: a layer or an upload the registry sends to another host goes there
  without it, and a challenge from that host is not answered. That rule and the parsing are `registry-auth`; the
  sending is each module's own, blocking `java.net.http` in `image-build` and http4s in the tool.

## 10. The speed test

- `POST /pull-tests {source: "warehouse" | "s3", hour}`. One at a time per instance; a second returns 409.
- Both sources read `run_id, task_type, state, recorded_at, input, calls, output` (Parquet projection; explicit
  `SELECT` list). Bytes are counted by one shared function: UTF-8 length of strings, length of binaries, 8 for the
  timestamp, 0 for null. Rows are counted and dropped.
- Warehouse: streaming result set, query timeout, a SELECT-only user. Steps timed: connect, query, fetch.
- S3: files are listed with sizes; a byte budget (`SPEED_TEST_MEMORY_BUDGET`) admits up to `SPEED_TEST_FILES_AT_ONCE`
  files, each downloaded whole and decoded in memory. A file larger than the budget fails the test with
  `file larger than memory budget (SPEED_TEST_MEMORY_BUDGET)`. Steps timed: list, download, decode.
- The row carries a lease that the instance running the test renews; a `running` test whose lease has run out reads
  as `failed: instance lost`.
  A read that breaks down in a way that has no word of its own ends the test as `failed: internal error`.
- This is the one place recorded bytes enter the tool's process. They are counted and dropped.

## 11. API

JSON. Errors are `{"error": "<fixed words>", "field": "<name>"}`. Ids are UUIDs. Exact shapes in `docs/api.md`, which
is written by hand and points at the samples in `contract/` that the Scala codecs and the zod schemas are tested
against; `ApiDocumentSpec` keeps it in step.

- `POST /replays`: 400 for validation (hour format, from ≤ to, at most 31 days, handler not in the image,
  adapter-api unsupported, an image that is not a replay image), 404 for an unknown image, 502 when the registry
  fails or does not answer within 60 s. The request does not name lanes: the replay is stored with the `REPLAY_LANES`
  of the instance that answers, and every instance replays it with that number.
- `GET /replays`: the newest 100, never selecting the report, and `more` when older ones match too; filters `status`,
  `handler`, `q`.
- `GET /replays/{id}`: the replay, live progress from `replay_hour` (so any instance answers the same), queue
  position (itself and the older replays that still have a queued hour, which are the ones claimed before it), and
  the report when it exists.
- `GET /replays/{id}/timings`: per hour and attempt: claim (queued, or the end of the attempt before, to claimed),
  image (pull or cache), JVM start (spawn to `Ready`), wait (`StartHour` to first run), replay (first to last run),
  save (the transaction).
- A body or a query parameter that does not read is 400 `invalid request` with the name of the field; nothing that
  was sent comes back or is logged. A body has to be `application/json` and at most 64 KiB. A request that breaks
  down is 500 `internal error`, and the log has the class of the error only.
- Every change is a POST. A POST that a browser sends from another site (`Sec-Fetch-Site`, or `Origin` against
  `Host` over plain HTTP) is 403 `cross-site request`; with the content type rule no page of another site can start
  or stop a replay through a reader's browser. That is not sign-in: a client that is not a browser sends neither
  header and is let through (section 14).
- Every answer carries `Cache-Control: no-store` unless it sets its own, `Vary: Accept, Accept-Encoding`,
  `Content-Security-Policy: frame-ancestors 'none'` and `X-Content-Type-Options: nosniff`.
- The tool serves the built pages from `WEB_DIR` on the same port. A GET whose path is a file in that folder gets the
  file (`assets/`, named after their content, cached for good; everything else `no-cache`). Any other GET whose
  `Accept` names `text/html` and not `application/json` gets `index.html`. Everything else is the API.
- A HEAD is answered as the GET of the same path, with its status and headers and no body. Answers are
  gzip-compressed for a client that accepts it.
- `/startup`: migrations applied. `/liveness`: the process, and that its heartbeat and its reaper still turn (503
  when one has not for 10 minutes; section 7, "Worker"). `/readiness`: the database. `/service/readiness`:
  database, registry and bucket, each under a 2 s timeout as `ok`, `slow` or `down`, and the queue (workers = live
  instances × hours in flight, busy = hours with a live lease, waiting = queued hours), and `memory`: the heap used,
  the heap's limit and the non-heap memory of the instance that answers, not of its replay JVM.

## 12. Pages

- Routes: `/replays`, `/replays/new`, `/replays/:id/:tab` with tab `overview | not-a-match | coverage | rules |
  hours`, `/service`. Filters, search, selected group, file and line live in the URL.
- Feature folders (`replays`, `new-replay`, `replay`, `service`), one `api/` client with a zod schema per endpoint,
  and the tokens and shared components in `web/src/design`. The top-level `design/` holds the mock-ups the pages
  started from; it is not a specification, and `docs/measurements.md` lists where the pages differ.
- A replay's page asks again every 3 s until the replay has ended, which is when `finishedAt` is set: a replay whose
  status is already `failed` or `stopped` is polled until its report is written. The lists of replays and of speed tests
  never stop: with nothing live they ask again every 30 s, so that a replay started elsewhere shows up. The Service page
  asks every 30 s. Every request has a 10 s timeout. Only a request that got no answer is tried again; an answer, also
  an error, is final.
- Each page is a chunk of its own, fetched when it is first opened. A page that cannot be fetched or that throws
  while it renders leaves the navigation in place and offers Reload. A replay's page whose first load failed offers
  "Try again", except for an unknown replay.
- Hours are picked and shown in Asia/Bangkok whatever the browser's zone.
- The New replay form has four steps: image, handler, hours, coverage. The image is picked from the list of pull
  request images or typed into its search as a commit or a tag. Lanes are not on the form (section 11).
- "Replay again" opens the form filled from the replay, with coverage on.
- The source view of the Coverage tab tints every marked line: covered green, partly covered amber, missed red.
- Light and dark theme. Until the reader picks one from the top bar the pages follow the system
  (`prefers-color-scheme`); the pick is kept in the browser's `localStorage`. A script in `index.html` sets the
  theme before the first paint.
- Motion: page and tab transitions, list entrance, verdict bar and progress fills, number count-up, the live
  indicator. All of it stops under `prefers-reduced-motion`, which the Playwright tests emulate.

## 13. Settings

Only from the environment. `Settings.load` collects every error, names the variable, never echoes the value, and the
process exits. Limits: lanes 1 to 64; hours in flight 1 to 8; attempts 1 to 10; a duration at most 7 days. Checks of
one setting against another: lease ≥ 3 × heartbeat; speed-test budget ≤ a quarter of the heap; the kept non-Match
runs of every hour in flight, at 4 KiB a run, ≤ half the heap; `BUCKET_CALL_TIMEOUT` shorter than the run time limit
and the read deadline together. A `DATABASE_URL` or `WAREHOUSE_URL` that holds a user or a password is refused, so a
password is only ever in the variable that is kept out of every text. The full table is in `docs/settings.md`.

## 14. Data safety

- Logs, errors, the database and the report carry counts, durations, fixed words, and names of fields, calls and
  settings. From handler code, JSON parsers and the Parquet reader only an exception's class is ever kept.
- The run id is the only recorded value stored. Paths are generalised (section 4) before they leave the engine. A
  path is generalised again whenever it is read, from a frame or from the database (`Path.read`), and a path whose
  call is not a name does not read: a frame of non-Match runs that carries one is malformed. The text of a group's
  reason is shown as stored. What the shape of a name cannot catch is in `docs/adapter.md`, "Known limits".
- Recorded runs live in replay JVM memory and are dropped. On disk: image layers only (jars, and the image's sources,
  which are code and not recorded runs).
- Both JVMs: `-XX:-HeapDumpOnOutOfMemoryError -XX:+ExitOnOutOfMemoryError -XX:+DisableAttachMechanism
  -XX:-CreateCoredumpOnCrash -XX:ErrorFile=/dev/null -XX:-UsePerfData`. The last one stops HotSpot from keeping its
  counters in a file under the temporary folder, a file a JVM writes unasked.
- A JVM that is killed with SIGABRT would still leave a core file, whatever its flags. The tool's image therefore
  starts the JVM from a shell that sets the core file limit to 0 and then `exec`s it, so the JVM is process 1 and the
  replay JVM inherits the limit. A deployment that starts the tool another way must set the limit itself.
- Tested with a canary: the mock personal fields carry a marker, and the end-to-end suite searches all container
  logs, a database dump and every API response for it.

### What the tool leaves to its deployment

The tool does not do these things. A deployment for more than a trusted team has to supply them.

| Not in the tool | What follows from it | What a deployment supplies |
|---|---|---|
| Sign-in, permissions, a record of who did what | whoever reaches the port can start and stop replays, and read run ids, differences and the sources of an image | a proxy that signs users in and logs their requests, and a network in which only the proxy reaches the port |
| A boundary around handler code | an image's code runs as the tool's own user. A cleared environment keeps nothing from it: it can read the tool's settings and files, and it can reach the network. The bucket's keys are in the environment of the replay JVM itself, so any library of a handler reads them without looking for them, and they open every hour, every handler's runs and the personal columns the tool never reads | trust in who may push to the registry repository; a bucket key that can only read, and only the export's prefix, best of an export without the personal columns; credentials that can do no more than the tool needs; a rule for outgoing traffic that allows only Postgres, the bucket, the registry and the warehouse |
| A check of a cached image after its pull | an image is checked against its digest while it is unpacked, and never again. The cache belongs to the user that handler code runs as, so that code can change the files another replay of the same digest will run | the same trust in who may push; an empty cache for an instance after an image that is not trusted |
| A check that the export of an hour is complete | an hour is replayed with the files that are there when it is claimed. Files that arrive later are not in its counts | replays that are started only for hours the export has finished |
| Metrics and alerts | the tool writes log lines, and `GET /service/readiness` gives the counts of the queue | collecting the logs, and an alert on `/readiness`, `/liveness` and warnings |
| Backups | the reports are only in Postgres | backups of Postgres |
| A default for how long a replay is kept | without `REPLAY_KEEP_FOR` every replay and its report stay for ever; what finalize alone reads is deleted when the replay ends (section 7, "Cleanup"). Rows of `speed_test` are never deleted | `REPLAY_KEEP_FOR` when replays may go, with the backups to match; a job that deletes old `speed_test` rows if they are many |
| Fairness between replays | replays are claimed oldest first, and an instance stays with its replay while it has an hour to claim. One replay of many hours holds every instance until it ends | more instances, shorter replays, or a Stop of the long one |
| A pin of an image at its build | the tool pins the digest when a replay starts. Until then a tag can be pushed again, and `image-build` reads the registry's answer as it comes | a registry that refuses to overwrite a commit tag, and a base image named by digest in the handler's CI |
| A way to give the replay JVM more options | the replay JVM gets the tool's flags, its heap and, with coverage, the agent. Its time zone and locale are those of the tool's container, which may differ from production's | a container whose `TZ` and locale match what the handler expects, or an adapter that sets what the handler needs |
| A pipeline that builds and publishes | the image build checks the class paths and runs no test | `make test` before an image is published, and `BUILD_COMMIT` given to the build |
| Separate instances for pages and replays, more than one registry repository | every instance serves the API, claims hours and runs a replay JVM, and all images come from `REGISTRY_REPOSITORY` | memory for all of that in each instance; one deployment for each repository |

## 15. The sample handler and mock data

`allocate-order` takes an order with lines (the work items). It calls `inventory.lookup` once per line,
`quota.reserve` once per order and `pricing.quote` once per order, branches on stock, quota and price, and writes a
state per line and an order summary. Each request carries a generated `traceId`, covered in both versions by an
approved `ignore` rule.
A second small handler, `release-order`, shares the image to show one image holding several handlers. Both adapters
are written with the kit, which is what proves it: the unit tests of the samples, the image build and the end-to-end
replays all go through it.

| v2 change | Shows as | Verdict | Rule in v2 | Rule in v2-approved |
|---|---|---|---|---|
| line field `warehouse` renamed `warehouseId` | `missing` and `added` on every allocated line | Expected mismatch | approved `expected` | same |
| line total rounded half-even, not half-up | `changed` at `state:/lines/*/total` on exact half cents | Mismatch | proposed `expected` | approved `expected` |
| new call `fraud.screen` for orders over a threshold | `unrecorded call` `fraud.screen` | Mismatch | none | none |
| bug: stock equal to the quantity asked is back-ordered | `changed` at `state:/lines/*/status` | Mismatch | none | none |

Each change is triggered by a predicate on the input and the recorded answers. The generator evaluates the predicates
itself and writes, per hour, the number of runs per combination to a file; the end-to-end tests assert the report
against that file, not against observed output.

Mock data is a function of the seed, the hour, the peak and the rates (`mock-data/README.md`): a volume curve with
quiet nights and busy days up to the peak, 50,000 runs by default. Hours 00 to 05 hold only clean `allocate-order`
runs. Other hours also hold `release-order` runs, runs of a task type no handler
owns, runs in a state the adapter does not know, malformed inputs, rows missing a column, and runs whose recording
lacks a call the handler makes. Personal fields carry the canary marker.

## 16. Tests

| Requirement | Test |
|---|---|
| 1 lane and many lanes give the same result | `engine`: one fixture hour at 1 and 16 lanes; e2e 4 at 1 and 8 |
| JVM dies / hangs / cannot be read / feeder dies | `tool.supervisor` against a scripted fake engine process, one test each |
| Methods scalac adds and classes a macro wrote do not mark a line | `tool.coverage`: `ScalaLinesSpec` and `GeneratedMethodsSpec` on Scala 2.13 class files, which the build compiles from `tool/src/test/coverage-fixture` |
| Coverage on costs little | bench: 8 lanes with coverage against 8 lanes without; e2e: a replay with coverage off starts a JVM without the agent |
| Adapters written with the kit are replayed by the real engine | `engine`: `KitAdapterSpec` loads the kit's test adapters as an image loads them, with a Scala library of their own, and replays them on the lanes; `make test-kit-consumers` builds an adapter against the published jars, and checks the names and the dependencies they are published with |
| Old protocol fails clearly, not retried | `tool.supervisor` with a fake engine speaking version 0 |
| Exactly one instance per hour and per finalize | `tool.queue` on Postgres with two workers; e2e 3 kills a container mid-hour |
| Rolling deploy | `tool.database.RollingDeploySpec`: the suites of queue, replays, report, coverage, speed test and health on a schema with an extra column in every table |
| Finalize at 1.7 million rows | volume test under the default statement timeout and a 512 MB heap |
| Each data-safety rule | canary tests at unit and e2e level; JVM flag test; no-write class-path check |

One command (`make test`) runs the format check, the tests of the build's own code, the unit and integration tests,
the kit consumer (`kit-consumers/gradle`: a build that compiles and tests an adapter against the published jars of
`kit` and `adapter-api`), the web checks and the end-to-end tests; a missing Docker fails it. Volume tests are a
separate target that the main command reports as not run. Every test HTTP client has connect and request timeouts,
and the stack fails fast when a port is taken.

The end-to-end tests start `docker-compose.yml` from nothing under a project name and host ports of their own, so a
developer's playground and its data are never touched. The image is tagged `replay-tool:<project name>`, so the tests do
not replace the playground's image either. They run one at a time against that one stack, as two Playwright projects:
`behaviour` is the folders `api` (the replays, against what the loader planted) and `pages` (the browser); `safety` is
the teardown of `behaviour`, so it runs after it, also when a behaviour test failed, and searches what it left behind.
The stack is removed at the end; with `E2E_KEEP=1` it stays, to look at after a failure, and the next run with it starts
on that stack. The volume replay and the bench (`docs/measurements.md`) use the same stack with their own hours, and lay
`e2e/compose.cpus.yml` over it: every container then runs on the same 8 CPUs (`E2E_CPUS` names another number), because
the targets are for a laptop with 8 cores.

No request can name lanes, so a test picks them by the instance it starts a replay on. `e2e/compose.lanes.yml` gives
each instance its `REPLAY_LANES` (`E2E_TOOL_1_LANES`, `E2E_TOOL_2_LANES`). The end-to-end tests run `tool-1` at one
lane, where a busy hour takes long enough to stop a replay or kill an instance mid-hour, and `tool-2` at eight, and
compare the reports of the two. The volume replay leaves both at the default. The bench creates its one instance
again with each lane count it measures.

## 17. Other kinds of adapter later

Adapters are written in Scala through the kit, and the kit serves one kind of handler, a class that takes its
clients as traits and returns its output or a `Future` of it. Four things are deliberately not built:

| Not built | What it would be |
|---|---|
| A legacy-agent adapter | an adapter for a handler of another kind than the one the kit serves. It depends on things production does not record yet |
| Recorded context | what production knew besides the input and the calls, such as flags and experiments, given to the handler from the recording |
| Recorded call failures | a call that failed in production, replayed as the same failure. The export's `calls` column has no failure field today |
| Call-order checks | a difference when the new code makes its calls in another order than production did. Calls are matched by what was asked, not by order (section 4) |

The system already allows each of them, for these reasons:

- **The tool knows nothing about kinds of handler.** The engine sees a `ReplayAdapter` and a `RecordedCalls`; the
  tool sees a description, counts, paths and fixed words (sections 4 and 6). A new kind of adapter is a new class in
  an image.
- **An image may hold several adapters.** Each is registered on its own line, and the manifest lists them by handler
  name (section 9). Adapters of different kinds can share an image, and a replay names one handler.
- **Each adapter scopes its own runs and carries its own rules.** `taskTypes()` and `states()` decide which runs are
  an adapter's, and `rules()` and `coverage()` are its own, so a second kind of adapter beside the first changes no
  verdict of the first.
- **The contract is Java and images load in isolation.** Whatever an adapter is built on, the kit or something
  else, is loaded by the image's class loader and shares only `replay.adapter.*` with the engine. A second kit, or
  one for another Scala version, needs no change to the tool.
- **The kit does not assume it is the only one.** `HandlerReplay` is one implementation of the contract, and neither
  the engine nor the tool names it. `Recorded` can only be made by the kit, so it can gain recorded context without
  breaking an adapter, and `fake` can gain parameters the same way.

All four are additive changes to the contract: a default method on `ReplayAdapter` or `RecordedCalls`, or a static
factory, and `AdapterApi.VERSION` up by one (section 4, "Description and versioning"). Recorded context and recorded
call failures also need columns or fields the export does not have (section 3). None of them needs a change to what
exists, and none is started.
