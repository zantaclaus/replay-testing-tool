# Replay Tool: conventions

How code is written in this repository, so that new code looks like the code already here. `docs/architecture.md`
says how the tool is built and why; this document says how to change it. Every rule points at a file that follows
it. Line numbers are those of the day this was written and drift; the file is what counts.

Contents: [1. How to work here](#1-how-to-work-here) · [2. Scala](#2-scala) · [3. TypeScript](#3-typescript) ·
[4. Unit tests, Scala](#4-unit-tests-scala) · [5. Unit tests, web](#5-unit-tests-web) ·
[6. End-to-end tests](#6-end-to-end-tests) · [7. Contract samples](#7-the-shared-contract-samples) ·
[8. Documentation](#8-documentation-style) · [9. What we do not do](#9-what-we-do-not-do)

## 1. How to work here

### Where a change goes

| The change | Goes in | Also touch |
|---|---|---|
| A word of the shared vocabulary (hour, verdict, reason, path, rule pattern) | `domain/` | its `*Spec`, `docs/architecture.md` if a word is new |
| A frame between tool and replay JVM, the engine's command line | `protocol/` | both `engine/` and `tool/supervisor` |
| Reading the export | `recording/` | never a write: see [the build check](../build-logic/src/main/kotlin/replay/build/NoBucketWrites.kt#L15) |
| What happens inside the replay JVM | `engine/` | |
| Loading an image's adapters and describing them, for the replay JVM and for `image-build` alike | `image-adapters/` | no Parquet, S3 or Hadoop dependency: the CI command carries this module |
| What a handler author implements | `adapter-api/` (Java 17) | `docs/adapter.md`; only add default methods and static factories |
| What a Scala handler author writes an adapter with | `kit/` (Scala 2.13) | `docs/adapter.md`, the sample adapters, the build under `kit-consumers/`; from the kit's first release on, an adapter that compiles keeps compiling |
| A job of the service | the `tool` package that owns the job (table in `docs/architecture.md` section 2), with its own SQL | `RollingDeploySpec` when the package gains a spec for its statements |
| A schema change | a new file in [tool/src/main/resources/db/migration](../tool/src/main/resources/db/migration) | never an existing migration; the places listed under "Migrations" in section 2 |
| A fixed word of a closed set (a status, a cause, a failure, a reason kind, a warning) | the Scala `enum` that owns the set | the zod enum in `web/src/api`, the label or sentence map of the page that shows it, `docs/glossary.md`, `docs/api.md` when it lists the set, a `contract/` sample that carries the word; two releases, as "Migrations" in section 2 says |
| An API body | `contract/` sample, Scala codec, zod schema, `docs/api.md` | section 7 |
| An error the API answers | [ErrorWord](../tool/src/main/scala/replay/tool/api/ErrorWord.scala#L8), [Refusals](../tool/src/main/scala/replay/tool/api/Refusals.scala#L7), [errorMessage.ts](../web/src/api/errorMessage.ts#L4), the table in `docs/api.md` | |
| A setting | a `*Settings` class in `tool/settings` | `docs/settings.md`, `SettingsSpec` |
| A library or its version | [gradle/libs.versions.toml](../gradle/libs.versions.toml), then the `build.gradle.kts` of the module that uses it | `kit-consumers/gradle/build.gradle.kts` and step 1 of `docs/adapter.md`, when it is a version a handler's build names. When `compatibleScalaLibraries` fails over versions, raise the libraries it names together; when it names one library for two Scalas, take one of the two out (`docs/architecture.md` section 2) |
| A compiler flag, a test setting or a build check that modules share | the plugin in [build-logic](../build-logic/src/main/kotlin) | never a copy in a module's `build.gradle.kts`. A check of a class path hangs on the module's `classPathChecks` (section 2, "Modules"). A rule of the build that has cases of its own gets a test in `build-logic/src/test/kotlin` |
| A page or a part of one | the feature folder under `web/src` | its logic in a `.ts` beside it, with a test |
| A reusable visual part | `web/src/design` (not the top-level `design/`, which holds the first mock-ups) | no API, no query, no domain type |
| A behaviour across processes | `e2e/tests/api` or `e2e/tests/pages` | |

### Definition of done

- `make test` passes. It needs Docker and stops at the first failure ([Makefile](../Makefile#L46)).
- While working, run the part you changed:

  | Part | Format | Check | Test |
  |---|---|---|---|
  | Scala | `./gradlew format` | `./gradlew formatCheck`, `./gradlew testClasses` | `./gradlew :tool:test`, `./gradlew :tool:test --tests "replay.tool.queue.*"` |
  | `build-logic/` | | | `./gradlew :build-logic:check` |
  | `web/` | `npm --prefix web run format` | `npm --prefix web run lint`, `npm --prefix web run typecheck` | `npm --prefix web test`, `npm --prefix web run build` |
  | `e2e/` | `npm --prefix e2e run format` | `npm --prefix e2e run lint`, `npm --prefix e2e run typecheck` | `npm --prefix e2e test` |

- Gradle does not run a module's tests again when nothing they depend on changed: it prints the counts of their last
  run, also when Docker is not running. `--rerun` after the task runs them again (`./gradlew :tool:test --rerun`).
- A build that ran tests ends with how many passed, failed and were skipped, for each module and in all. A full run
  counts one skipped test, in `tool`: `FinalizeVolumeSpec` ignores itself as a whole without `-Pvolume`, and such a
  suite counts as one. With `--tests` the skipped column shows `-`: munit reports every test a filter leaves out as
  skipped, and nothing tells those from ignored tests. A filter that leaves a module no test to run fails its test
  task, so name the module before `--tests`. A module whose test task failed although no test did, for example because
  its JVM died, is listed as `not counted: the task failed, and not by a test`, and the last line is then
  `total of the others`. When the JVM dies after a test failed, the counts are those up to that moment.
- `./gradlew test` does not run the tests of the build's own code, and the counts leave them out:
  `./gradlew :build-logic:check` runs them, and `make test` runs both.
- Every module is compiled, tested and run with JDK 21, whatever JDK starts Gradle
  ([replay.module.gradle.kts](../build-logic/src/main/kotlin/replay.module.gradle.kts#L22)). Gradle does not download
  a JDK: without a JDK 21 on the machine the build stops and says so.
- Before the npm commands, once: `npm --prefix web ci`, and for `e2e/` also `npm --prefix e2e ci` and
  `npm --prefix e2e exec playwright install chromium`. `e2e/` reads the tool's answers with the schemas of `web/`, so
  it needs both installs. `make test` does all three.
- New behaviour has a test at the lowest level that can show it. Code that handles text which could hold a recorded
  value has a canary test (section 4).
- The docs that describe the changed behaviour are changed in the same piece of work (section 8).
- Nothing is committed or pushed unless that was asked for.
- The volume tests and the bench are not part of done. Run `make test-volume-finalize`, `make test-volume-replay` or
  `make bench` when the change could move what they measure.

### Rules that hold everywhere

- Let no recorded value reach a log line, an error, the database or the report. They carry counts, durations, fixed
  words and names of fields, calls and settings; the run id is the only recorded value stored
  (`docs/architecture.md` section 14).
- Use the domain words exactly, and the same fixed words in code, API, database and pages: replay, hour, run, lane,
  verdict (Match, Expected mismatch, Mismatch, Couldn't replay), reason, difference, rule, attempt, instance,
  position, lease, heartbeat, claim, holder, solo, finalize, report, group, image, pin, handler, adapter, export.
- Say "lanes" for the runs a replay JVM replays at once, and never let a request name them: they are the
  `REPLAY_LANES` of the instance that answers
  ([Replays.scala](../tool/src/main/scala/replay/tool/replays/Replays.scala#L20), `docs/architecture.md` section 11).
- Know one mismatch of names: the feature is "speed test" in code, docs and pages and `pull-tests` in URLs and
  contract file names ([ApiRoutes.scala](../tool/src/main/scala/replay/tool/api/ApiRoutes.scala#L53)).

## 2. Scala

### Modules

- Keep `tool` free of `engine` and `adapter-api`; the two sides share `protocol`, `recording` and `domain`, and talk
  only in `protocol` frames. Why: the replay JVM and the service then cannot drift apart in anything but a frame.
  The build check `noEngineInTool` fails when either is on a class path the main code of `tool` is compiled or run
  with, directly or through another module
  ([NoEngineInTool.kt](../build-logic/src/main/kotlin/replay/build/NoEngineInTool.kt#L16),
  [tool/build.gradle.kts](../tool/build.gradle.kts#L44)). See the module table in `docs/architecture.md` section 2.
- Use cats-effect, http4s, doobie and fs2 in `tool` only; write every other module as plain Scala with `Either`,
  `Option` and JDK threads. Why: the engine shares a JVM with handler code.
- Never add a write or delete against the bucket to `recording`, `engine` or `tool`; only `mock-data` writes.
  Why: `noBucketWrites` and `noHadoopFileSystems` fail `./gradlew test` and `./gradlew stage`
  ([NoBucketWrites.kt](../build-logic/src/main/kotlin/replay/build/NoBucketWrites.kt#L15),
  [NoHadoopFileSystems.kt](../build-logic/src/main/kotlin/replay/build/NoHadoopFileSystems.kt#L14)).
- Hang a new check of a class path on the module's `classPathChecks`
  ([replay.module.gradle.kts](../build-logic/src/main/kotlin/replay.module.gradle.kts#L62)). Why: it is the one task
  a module's tests and `./gradlew stage` ask for, so a check that hangs there runs with both. The four checks are
  listed in `docs/architecture.md` section 2.
- In `tool`, put code in the package that owns the job and keep that package's SQL inside it. There is no
  persistence layer. Exemplar: [queue/Claim.scala](../tool/src/main/scala/replay/tool/queue/Claim.scala#L14).
- Keep `adapter-api` Java 17 with no dependencies, compiling clean under `-Xlint:all -Werror` with complete Javadoc
  ([adapter-api/build.gradle.kts](../adapter-api/build.gradle.kts#L16)).
- Keep `kit` on the Scala library and `adapter-api` (provided) alone: no JSON library, no `domain`, no `engine`.
  Why: it is loaded inside the image beside the handler's own libraries, and whatever it brought could clash with
  them. `kit` and the sample handlers are Scala 2.13; see "Scala 2.13" at the end of this section.

### Files, names, visibility

- Write one top-level concept per file, named after it, and keep files small.
  Exemplar: [StartRefusal.scala](../tool/src/main/scala/replay/tool/replays/StartRefusal.scala#L8).
- Name things in short whole English words. No `Impl`, `Service`, `Manager` or `Repository` suffix: the queue has
  `Claim`, `Reaper`, `Heartbeat`, `HourSave`.
- Name a lambda parameter after what it holds (`hour => ...`, `failure => ...`), not `x`
  ([Hour.scala](../domain/src/main/scala/replay/domain/Hour.scala#L25)).
- Name factories `of`, `from`, `parse`, `read`, `open`, `load`, `resource` or `create`, and `start` for one that
  begins running a thread, a process or a JVM.
- Mark everything that is not a package's public surface `private[<package>]`
  ([StartChecks.scala](../tool/src/main/scala/replay/tool/replays/StartChecks.scala#L9),
  [Refusals.scala](../tool/src/main/scala/replay/tool/api/Refusals.scala#L7)).
- Give a public type a `/** ... */` that says what it is and why in plain sentences; document a parameter with
  `@param name` and its text on the next line
  ([QueueSettings.scala](../tool/src/main/scala/replay/tool/settings/QueueSettings.scala#L8)).
- Use `//` only for a reason the code cannot show, next to the line
  ([NextStep.scala](../tool/src/main/scala/replay/tool/worker/NextStep.scala#L37)). Never narrate history or restate
  the code.

### Modelling

- Model a validated value as a `final case class` with a `private` constructor and a companion `parse` that returns
  `Option`; expose its canonical string as `text`. Exemplar:
  [Hour.scala](../domain/src/main/scala/replay/domain/Hour.scala#L12).
- Declare every case class `final`. Model a closed set as a Scala 3 `enum`, also when its cases carry data
  ([FromEngine.scala](../protocol/src/main/scala/replay/protocol/FromEngine.scala#L11),
  [ImageReference.scala](../tool/src/main/scala/replay/tool/images/ImageReference.scala#L6)). Use a `sealed trait`
  with `final case class` cases only when a case needs a constructor of its own that is not public, or when the set
  has cases under cases ([Path.scala](../domain/src/main/scala/replay/domain/Path.scala#L9),
  [HourOutcome.scala](../tool/src/main/scala/replay/tool/supervisor/HourOutcome.scala#L7)).
- Give an enum that is written to JSON, SQL, logs or the API a `word: String` in plain lower-case English, and derive
  its codec with `FixedWord.codec` (and its doobie `Meta` with `StoredWords.fixedWord` when it is stored).
  Why: one set of words everywhere; a word outside the set does not decode and the failure does not repeat it.

  ```scala
  /** Why a run is not a Match. The kind alone decides the verdict. */
  enum ReasonKind(val word: String, val verdict: Verdict):
    case OutOfScope extends ReasonKind("out of scope", Verdict.CouldNotReplay)
    ...
  object ReasonKind:
    given Codec[ReasonKind] = FixedWord.codec(values)(_.word)
  ```

  From [ReasonKind.scala](../domain/src/main/scala/replay/domain/ReasonKind.scala#L5); a stored one is
  [HourStatus.scala](../tool/src/main/scala/replay/tool/queue/HourStatus.scala#L22). An enum that never leaves the
  process has no word ([NextStep.scala](../tool/src/main/scala/replay/tool/worker/NextStep.scala#L4)).
- Put named constants and smart constructors in the companion; put derived values on the type as parameterless
  `def`s. A constant is a `val` in PascalCase (`RowGroupRuns`, `ListLimit`, `MostPauses`).
- Keep a decision pure and its shell thin: the rule is a function of plain values, and the class that holds the
  transactor or the threads only calls it. Exemplars:
  [NextStep.of](../tool/src/main/scala/replay/tool/worker/NextStep.scala#L32),
  [StartChecks.range](../tool/src/main/scala/replay/tool/replays/StartChecks.scala#L13) called from
  [Replays.start](../tool/src/main/scala/replay/tool/replays/Replays.scala#L33).
- Pass a collaborator as a function value or a concrete class, not as a trait with one implementation.
  Why: a test replaces one function instead of mocking. Exemplars:
  [Api.scala](../tool/src/main/scala/replay/tool/api/Api.scala#L25), wired by method references in
  [Main.scala](../tool/src/main/scala/replay/tool/Main.scala#L65).

### Failures

- Return an expected failure as a value: `Option` for "does not parse", `Either[<enum>, A]` otherwise,
  `IO[Either[..]]` in `tool`. Name the left type `...Refusal`, `...Failure`, `...Problem` or `...Fault`
  ([Replays.scala](../tool/src/main/scala/replay/tool/replays/Replays.scala#L33)).
- Translate a refusal to HTTP in one place: a case in `ErrorWord` (words and status), a line in `Refusals.error`,
  answered with `Answers.failed(word, field)`. The body is always `{"error": <fixed words>, "field": <name>}`.

  ```scala
  def error(refusal: StopRefusal): ErrorWord = refusal match
    case StopRefusal.UnknownReplay => ErrorWord.UnknownReplay
    case StopRefusal.ReplayEnded => ErrorWord.ReplayEnded
  ```

  From [Refusals.scala](../tool/src/main/scala/replay/tool/api/Refusals.scala#L23). `ApiDocumentSpec` fails when
  `docs/api.md` lacks an error word.
- Turn a caught `Throwable` into a value at the boundary and keep only `getClass.getName`.
  Why: a message from handler code, a parser, the Parquet reader, JDBC or the registry may quote recorded bytes.
  Exemplars: [ExportFailure.catching](../recording/src/main/scala/replay/recording/ExportFailure.scala#L22),
  [Replays.readReport](../tool/src/main/scala/replay/tool/replays/Replays.scala#L92).
  A message is read in two places only, and each says why: our own `HourNotSaved`, whose message is a fixed text and
  an SQL state, and a missing class's name in the engine's `Adapters`, kept only when it is shaped like a class name.
- Make a decoder's or parser's error text a constant that never echoes the input
  ([Hour.scala](../domain/src/main/scala/replay/domain/Hour.scala#L53),
  [Environment.scala](../tool/src/main/scala/replay/tool/settings/Environment.scala#L14)).
- Build every `Path` through `Path.state`, `Path.request` or `Path.read`, so a segment that is not a name becomes `*`
  ([Path.scala](../domain/src/main/scala/replay/domain/Path.scala#L28)).
- Give a case class that holds recorded values a `toString` that prints counts and names of calls only, and test it
  with a canary: the derived one prints every field
  ([RecordedRun.scala](../recording/src/main/scala/replay/recording/RecordedRun.scala),
  [RecordedCall.scala](../engine/src/main/scala/replay/engine/calls/RecordedCall.scala)).
- Wrap a password or key in `Secret`, whose `toString` hides it, and read it from the environment, never from
  arguments ([Secret.scala](../domain/src/main/scala/replay/domain/Secret.scala#L4)). `registry-auth` depends on no
  other module, so it holds a registry password in a class of its own with the same `toString` rule
  ([Credentials.scala](../registry-auth/src/main/scala/replay/registryauth/Credentials.scala#L7)). There is no third
  way.

### Logging

- In `tool`, log through `private val logger = Slf4jLogger.getLogger[IO]`, one line made of ids, hour text, fixed
  words and class names ([ImageProblem.scala](../tool/src/main/scala/replay/tool/replays/ImageProblem.scala#L18)).
- Log a failure once, where it becomes an answer.
- Rely on the log pattern for exceptions: it writes the classes of the chain and never a message
  ([ThrownClasses.scala](../tool/src/main/scala/replay/tool/ThrownClasses.scala#L6),
  [logback.xml](../tool/src/main/resources/logback.xml#L2)).
- Print nothing from `engine`. Only the two CLIs (`image-build`, `mock-data`) and the settings errors of `Main`
  print.

### Effects (`tool`)

- Acquire everything that must be released as a `Resource`, and compose the instance in the one for-comprehension of
  [Main.instance](../tool/src/main/scala/replay/tool/Main.scala#L31). What is acquired last is released first; place
  a new resource for the shutdown order you need.
- Never call a bare `.start` on an `IO`. Run a fibre with `.background`, a `Supervisor` or `race`
  ([Worker.scala](../tool/src/main/scala/replay/tool/worker/Worker.scala#L50)).
- Wrap blocking calls (files, process, tar, JaCoCo, JDBC, the S3 SDK) in `IO.blocking`, or `IO.interruptible` when
  cancellation must unblock them
  ([EngineSocket.scala](../tool/src/main/scala/replay/tool/supervisor/EngineSocket.scala#L42)).

### Database

- Write SQL as doobie `sql`/`fr` interpolations in a `private[pkg] object` that returns `Query0`, `Update0` or
  `ConnectionIO`; let the class that holds the `Transactor` compose them and call `.transact` once per unit of work
  ([Claim.scala](../tool/src/main/scala/replay/tool/queue/Claim.scala#L14),
  [Replays.scala](../tool/src/main/scala/replay/tool/replays/Replays.scala#L58)). A class with one or two statements
  keeps them in its own companion, `private[pkg]`
  ([Reaper.scala](../tool/src/main/scala/replay/tool/queue/Reaper.scala#L21)).
- Name every column in every `SELECT`, `INSERT` and `RETURNING`; never `SELECT *`. Write keywords in upper case and
  cast aggregates (`::int`, `::bigint`). Why: an older instance must keep working on a schema with more columns
  ([ReplayQueries.scala](../tool/src/main/scala/replay/tool/replays/ReplayQueries.scala#L39)).
- Bind values with `$`. Splice text with `Fragment.const` only for a trusted constant, and say why
  ([HourStatus.scala](../tool/src/main/scala/replay/tool/queue/HourStatus.scala#L16)).
- Make every status change conditional on the state it leaves (`WHERE status = <from>`, `holder = me AND attempt =
  n`), treat zero rows as "lost, write nothing", and answer which of the two happened as a `WriteResult`, not a
  `Boolean` ([HourSave.scala](../tool/src/main/scala/replay/tool/queue/HourSave.scala#L27),
  [HourQueue.scala](../tool/src/main/scala/replay/tool/queue/HourQueue.scala#L137)).
- Write a lease as the time it ends, `Lease.until(lease)`, and compare it with `now()` when reading. Why: every
  instance then agrees on when a lease ends, whatever its own `QUEUE_LEASE`
  ([Lease.scala](../tool/src/main/scala/replay/tool/database/Lease.scala#L11)).
- Lock the replay's row first in any transaction that changes a replay's hours as a whole. Why: one lock order,
  no deadlock ([Claim.lockReplay](../tool/src/main/scala/replay/tool/queue/Claim.scala#L72)).
- Store an hour as its ten digits and a fixed word as the word JSON uses, through the `Meta` instances
  ([StoredWords.scala](../tool/src/main/scala/replay/tool/database/StoredWords.scala#L11)).

### Migrations

- Add a migration as `V<n>__<snake_case>.sql`; never edit one that exists.
- Start it with `SET LOCAL lock_timeout = '5s';`, only add (new columns nullable or defaulted; no rename, drop or
  type change), and explain each column in a `--` comment. Why: an instance of the version before keeps working
  while it is applied. Exemplar, with the rules at its head:
  [V1__replays.sql](../tool/src/main/resources/db/migration/V1__replays.sql#L1).
- Leave a column that nothing reads in place: a drop is not an addition.
- A whole migration, as the next one would look:

  ```sql
  SET LOCAL lock_timeout = '5s';

  -- A line the engineer gave when starting the replay. Null for a replay started without one.
  ALTER TABLE replay ADD COLUMN note text;
  ```

- With a migration, change in the same piece of work: the statements that read or write the column, each naming it;
  the table diagram of `docs/architecture.md` section 7 when the column is a key or one the queue turns on, and its
  count of tables and "all made by `V1__replays.sql`" for a new table; the list of tables in
  [NewerSchema.scala](../tool/src/test/scala/replay/tool/database/NewerSchema.scala#L11) for a new table.
- Add a fixed word in two releases: the first can read it, the second writes it. Why: an instance of the version
  before fails on a row, a report or a frame whose word it does not know, and a new word needs no migration that
  would warn of it. For the same reason the schema has no `CHECK` on a set of words that grows (causes, failures,
  reason kinds).
- A database made by another text of an existing migration does not start: Flyway compares checksums. A deployed
  migration is therefore never edited; a playground made from an older checkout is made anew with `make reset`.

### JSON

- Derive an object codec with `derives Codec.AsObject`; write a string-shaped value with a hand-made `Codec.from` in
  the companion:

  ```scala
  given Codec[Hour] = Codec.from(
    Decoder.decodeString.emap(text => parse(text).toRight("not an hour (yyyyMMddHH)")),
    Encoder.encodeString.contramap(_.text)
  )
  ```

  From [Hour.scala](../domain/src/main/scala/replay/domain/Hour.scala#L52).
- In an API answer and in the stored report, leave an absent value out and never write `null`: print both with
  [JsonStyle.printer](../tool/src/main/scala/replay/tool/database/JsonStyle.scala#L8). Frames and `jsonb` columns
  that only the tool reads are printed with `noSpaces`.
- Let decoders ignore unknown fields, and make a new field optional. Why: an older instance reads what a newer one
  wrote ([ContractSpec.scala](../tool/src/test/scala/replay/tool/api/ContractSpec.scala#L83)).

### Settings

- Read settings only from the environment, once, in `Settings.load`. A group is a `final case class XSettings` with
  `private[settings] def read(env)` built from `env.required/optional/ifSet("VAR")(parser)` and `mapN`
  ([QueueSettings.scala](../tool/src/main/scala/replay/tool/settings/QueueSettings.scala#L43)).
- Collect every error, name the variable, never echo its value.
- Report a cross-check only when both values are valid on their own.
- Add a new variable to `docs/settings.md` and to `SettingsSpec`.

### Formatting and compiler

- Write Scala 3 indentation syntax: no braces around templates, `if ... then`, colon-lambdas (`.map: x =>`), `given`,
  `derives`. At most 120 columns, no alignment; scalafmt decides the rest ([.scalafmt.conf](../.scalafmt.conf)).
  `kit/`, the sample handlers and the coverage fixture are Scala 2.13 and differ (below).
- Order imports: libraries and `replay.*`, a blank line, then `java.*` and `scala.*`
  ([Replays.scala](../tool/src/main/scala/replay/tool/replays/Replays.scala#L3)). scalafmt does not sort them.
- Write code that compiles under `-Wunused:all -Wvalue-discard -Werror`
  ([replay.scala3-module.gradle.kts](../build-logic/src/main/kotlin/replay.scala3-module.gradle.kts#L16)). Discard a
  result on purpose with `val _ = ...`, or `.void` in `IO`. There is no separate Scala linter.
- Format with `./gradlew format`. It runs the scalafmt of the version `.scalafmt.conf` names over the Scala sources of
  every module and of `kit-consumers/gradle`. `format` and `formatCheck` are tasks of every module, so
  `./gradlew :tool:format` formats one module. The `formatCheck` of a module is up to date while its sources and
  `.scalafmt.conf` are unchanged. The build files (`*.kts`) are not formatted.

### Scala 2.13 (`kit/`, the sample handlers and the coverage fixture)

`kit` is compiled with the Scala of the handlers it serves, and the sample handlers are written as such a handler
is. The coverage fixture is what the coverage tests of `tool` measure. Everything above holds there (one concept per
file, names, `private[kit]`, scaladoc, no recorded value in a message) except what follows.

- Write Scala 2.13 syntax: braces around templates and blocks, `if (...)`, `implicit`, `import x._`, `values: _*`,
  `Class[_]`. No `given`, `derives`, `enum`, `then`, colon-lambda or `?` wildcard
  ([Fake.scala](../kit/src/main/scala/replay/kit/Fake.scala#L43)).
- Model a closed set as a `sealed abstract class` or `sealed trait` with `final` cases, where Scala 3 code has an
  `enum` ([Refused.scala](../kit/src/main/scala/replay/kit/Refused.scala#L9)).
- Pass a type class as a context bound or an `implicit` parameter list (`[T: Manifest]`), and derive a circe codec
  in the companion with `deriveCodec`, where Scala 3 code writes `derives`.
- Refuse a declaration that cannot work by throwing a `Refused` of its own class, not by returning an `Either`.
  Why: the refusal must leave an adapter's constructor, and the image build reports only the class of what was
  thrown. Its message names classes and methods of the handler's code, never a value. A failure of the handler's
  JSON library is kept as the cause under a fixed message
  ([CodecFailed.scala](../kit/src/main/scala/replay/kit/CodecFailed.scala#L6)).
- Keep a constructor that an adapter has no need of `private[kit]`
  ([Recorded.scala](../kit/src/main/scala/replay/kit/Recorded.scala#L10)). Why: the kit can then add to it without
  breaking an adapter.
- In `kit`'s main code, avoid what Scala 2.12 lacks where that costs nothing: no `scala.jdk`, no `Regex.matches`, no
  `Option.when`. Why: a 2.12 build can then be added. Nothing compiles the kit on 2.12 today.
- Write code that compiles under `-Wunused -Wvalue-discard -deprecation -feature -Werror -release 17`
  ([replay.scala213-module.gradle.kts](../build-logic/src/main/kotlin/replay.scala213-module.gradle.kts#L17)). Discard
  a result on purpose with `val _ = ...`, as in Scala 3.
- Keep the scaladoc of `kit` free of warnings. A broken `[[link]]` or any other scaladoc warning fails
  `./gradlew publishKit`, which packs the pages into the documentation jar
  ([StrictScaladoc.kt](../build-logic/src/main/kotlin/replay/build/StrictScaladoc.kt#L22)). `./gradlew test` does not
  run scaladoc: check with `./gradlew :kit:scaladoc`.
- Write a test as `test("...") { ... }` and a table of cases as `for ((what, ...) <- cases) test(s"...") { ... }`
  ([FakeSpec.scala](../kit/src/test/scala/replay/kit/FakeSpec.scala#L375)). The rules of section 4 hold.
- Write what a coverage test measures in [tool/src/test/coverage-fixture](../tool/src/test/coverage-fixture), a
  module of its own (`coverage-fixture` in `settings.gradle.kts`). Why: the tests of `tool` are Scala 3, whose
  compiler writes other class files than a handler's.
- Format with the same commands. [.scalafmt.conf](../.scalafmt.conf) overrides these folders: dialect `scala213`,
  and the two rewrites to Scala 3 syntax off. Columns and alignment are as everywhere.

## 3. TypeScript

`web/` and `e2e/` are two npm packages with the same Prettier, ESLint and compiler strictness. `e2e/` imports the
zod schemas of `web/src/api` to read the tool's answers, so it needs `web/node_modules` as well as its own. They
differ in two habits: `web/` declares shapes with `type`, `e2e/` with `interface`; and `web/` names a module constant
that is a literal value or a fixed list of words in `SCREAMING_SNAKE_CASE` (`LIVE_POLL_MILLIS`, `REPLAY_TABS`) and
everything else in camelCase (a schema, a lookup `<thing>Of`, query options, `paths`, whatever a module exports as
its API), where `e2e/` names every constant in camelCase. Follow the package you are in.

### Layout (`web/src`)

- Put a page in its feature folder (`replays`, `new-replay`, `replay` with one subfolder per tab, `service`), the
  HTTP client in `api/`, routing and frame in `app/`, shared helpers in small named folders (`time/`, `url/`,
  `theme/`, `words.ts`).
- Keep `web/src/design` free of the domain: its components take plain props (label, tone, share), and never call
  the API or TanStack Query ([ProgressBar.tsx](../web/src/design/ProgressBar.tsx#L7)).
- Move every decision about what a page says (labels, tones, counts, filters, form checks) into a pure `.ts` beside
  the component that returns a plain object, and unit-test it; keep the `.tsx` to layout. Exemplar:
  [replayState.ts](../web/src/replays/replayState.ts#L19).

### Components

- Write a component as a named `export function Name(props)` with a local `type Props`, destructured in the
  signature. No default export, no `React.FC` ([Banner.tsx](../web/src/design/Banner.tsx#L5)).
- When a design component wraps a native element, type its props as `ComponentProps<'el'>` plus the extras, default
  `type="button"` on a button, merge `className` through `classNames()` and spread the rest
  ([Button.tsx](../web/src/design/Button.tsx#L14)).
- Comment the why only: one JSDoc sentence on an exported function, component or a prop that is not obvious, in
  domain words; an inline `//` where the code would otherwise look wrong
  ([StopButton.tsx](../web/src/replay/StopButton.tsx#L20)).

### Styling

- Style a component with a `Name.module.css` beside it, imported as `styles`; pick a variant by indexing the module
  with the prop (`styles[variant]`). Use inline `style` only for a value computed at run time, or for the width of a
  table column.
- Never write a colour literal outside [web/src/design/tokens.css](../web/src/design/tokens.css). Take the radius
  of a card or a control, a shadow, a duration and the easing of a transition from its custom properties too. Written
  in place: `border-radius: 50%`, a radius of a few pixels on a small mark, and the easing keyword of a looping
  animation (`linear` in `Skeleton.module.css`, `ease-in-out` in `HourGridCard.module.css`).
- When you add a token, define it under `:root` and override it under `:root[data-theme='dark']` when the dark value
  differs, with a comment when it departs from the mock-ups for contrast
  ([tokens.css](../web/src/design/tokens.css#L111)).
- Express status colour as a `Tone` chosen in a logic module and applied with `tone.module.css`
  ([tone.ts](../web/src/design/tone.ts#L1), [tone.module.css](../web/src/design/tone.module.css#L1)).
- Import Motion only in [web/src/design/motion.tsx](../web/src/design/motion.tsx#L1) and use its wrappers with the
  shared `duration` and `easeOut`. `App.tsx` imports `MotionConfig`, and nothing else does.
- Make every animation end in its final state at once under `prefers-reduced-motion`
  ([motion.tsx](../web/src/design/motion.tsx#L32), [global.css](../web/src/design/global.css#L55)). Why: the unit
  tests and Playwright both emulate it, so a number is final as soon as it shows.

### The API edge

- Call the tool only through `getJson`, `postJson` and `post` of [api/http.ts](../web/src/api/http.ts#L40), with a
  zod schema for the answer. Never call `fetch` elsewhere and never cast a response.
- Declare one `<name>Schema` per API body in `api/<resource>.ts` and derive the type with `z.infer`; hand-write no
  type for an API body in `web/` ([replays.ts](../web/src/api/replays.ts#L106)).
- Throw only the three error classes of `http.ts` and branch with `instanceof`. `UnexpectedResponseError` carries the
  paths at fault and never what was there ([http.ts](../web/src/api/http.ts#L33)).
- Define every query once in [api/queries.ts](../web/src/api/queries.ts#L35) with `queryOptions()` and a key that
  starts with the resource (`['replays']`, `['replays', id]`). Why: invalidating the list key refreshes every replay.
- Set polling with `pollOf` (3 s while something is live, 30 s for an idle list, `false` for a replay that has ended,
  which is one with a `finishedAt` and not one with a final status), not with an interval of your own
  ([queries.ts](../web/src/api/queries.ts#L24)).
- Run a write with `useMutation` whose `mutationFn` is the api function and which invalidates the query key
  ([ReplaysPage.tsx](../web/src/replays/ReplaysPage.tsx#L38)).
- Show a failed request as `<Notice tone="bad">{errorMessage(error)}</Notice>`, keep data already on screen, and
  offer "Try again" only when nothing has loaded and asking again can help
  ([ReplaysPage.tsx](../web/src/replays/ReplaysPage.tsx#L98),
  [ReplayPage.tsx](../web/src/replay/ReplayPage.tsx#L52)).
- Give a new error word its sentence in the exhaustive
  [sentenceOf](../web/src/api/errorMessage.ts#L4). The type check fails until you do.

### State and routing

- Keep anything a reader could link to (filter, search, page, tab, file, line) in the URL through
  [useUrlState](../web/src/url/useUrlState.ts#L36) or route params, with defaults left out of the URL. Use `useState`
  for transient UI only. There is no global store and no context of our own.
- Declare routes only in [AppRoutes](../web/src/app/App.tsx#L48), build every link from
  [paths](../web/src/app/paths.ts#L5), and load a page with `lazy()` from its named export. A component of
  `web/src/design` takes its addresses as props ([Sidebar.tsx](../web/src/design/Sidebar.tsx#L22)).

### Loading, empty, accessible

- Model "not loaded yet" as an absent optional prop and render skeletons in the same layout with `aria-busy` or a
  `role="status"`; write a sentence for the empty case. No spinner, no blank area
  ([ReplaysTable.tsx](../web/src/replays/ReplaysTable.tsx#L10)).
- Give every card, navigation, table, progress bar and icon-only control an accessible name
  ([Table.tsx](../web/src/design/Table.tsx#L7), [IconButton.tsx](../web/src/design/IconButton.tsx#L4)).
  Why: tests find everything by role and name.
- Announce state with roles, not colour: an error is `role="alert"`, something still changing is `role="status"`
  ([Notice.tsx](../web/src/design/Notice.tsx#L15)).
- Make a popup complete for the keyboard: focus moves in on open, Escape closes, focus returns to the opener, Tab
  stays inside a modal question ([StopQuestion.tsx](../web/src/replays/StopQuestion.tsx#L24)).
- Use `aria-disabled`, not `disabled`, on a button that must keep the focus while its request is pending
  ([StopButton.tsx](../web/src/replay/StopButton.tsx#L20)).
- Build a form control on [design/Field](../web/src/design/Field.tsx#L17): a label bound with `htmlFor`, and a hint
  that is `role="alert"` when invalid.

### Strictness

- Pass `strict`, `noUncheckedIndexedAccess`, `noUnusedLocals/Parameters`, `verbatimModuleSyntax` and
  typescript-eslint `strictTypeChecked` with no suppression: no `any`, no non-null `!`, no `eslint-disable`, no
  `@ts-ignore` ([tsconfig.app.json](../web/tsconfig.app.json#L14), [eslint.config.js](../web/eslint.config.js#L10)).
  Handle `undefined` from indexing with `?.`, `??` or an explicit throw. An `as` appears only at an untyped boundary.
- Model a closed set as a string-literal union (from `z.enum` or an `as const` array) and map it with an exhaustive
  `Record<Union, ...>` or a `switch` without `default`. No TypeScript `enum`. Why: a new status then fails the type
  check everywhere it must be handled ([replayState.ts](../web/src/replays/replayState.ts#L27)).
- Prefix a promise you do not await with `void`, and wrap an event handler in braces so it returns nothing
  ([ReplaysPage.tsx](../web/src/replays/ReplaysPage.tsx#L91)).
- Format with Prettier: single quotes, 100 columns. `npm run lint` fails on an unformatted file.
- Name a file after its main export: `PascalCase.tsx` with `PascalCase.module.css`, `camelCase.ts` for logic,
  `useX.ts` for a hook, `X.test.ts(x)` beside the source. Name a schema `<thing>Schema` and a lookup `<thing>Of`.
- Format counts and shares through [words.ts](../web/src/words.ts#L4), not inline.

## 4. Unit tests (Scala)

### Rules

- Use munit only: `FunSuite` for pure code, `CatsEffectSuite` for `IO`. No mocking library, no property-testing
  library.
- Name the spec `<Subject>Spec.scala` in the subject's package, one class per file (`RollingDeploySpec.scala`, below,
  is the one file with many). The subject is a type, or a behaviour that several types make together (`SaveSpec`,
  `StartReplaySpec`, `OutageSpec`). Put shared test code in files
  named for what they are: `Fixtures.scala`, `<X>Suite.scala`, `Fake<X>.scala`,
  [TestSettings.scala](../tool/src/test/scala/replay/tool/TestSettings.scala#L8).
- Name a test as one lower-case sentence of behaviour in domain words, usually starting "a", "an", "the" or "every".
  A route test starts with the method and path. Never "should", "test" or a method name.
- Generate one test per case with a `for ... do test(s"...")` loop over a table
  ([HourSpec.scala](../domain/src/test/scala/replay/domain/HourSpec.scala#L19),
  [ApiRoutesSpec.scala](../tool/src/test/scala/replay/tool/api/ApiRoutesSpec.scala#L63)).
- Keep a test to arrange, one act, assert. In a plain suite separate them with blank lines; in an `IO` suite write
  one `for ... yield <assertions>` and return the `IO`. No `unsafeRunSync` in a test body.
- Assert whole values with `assertEquals(actual, expected)`; compare several things at once as a tuple or a row case
  class. Use `assert(condition, clue)` with the observed value as the clue for a range.
- Assert what can be observed (a returned value, a stored row, a frame, a file), not a call on a collaborator.
- Build data through a `Fixtures` object or a suite trait with short builders that take text
  ([domain Fixtures](../domain/src/test/scala/replay/domain/Fixtures.scala#L5),
  [QueueSuite](../tool/src/test/scala/replay/tool/queue/QueueSuite.scala#L38)). Use fixed, readable literals:
  December 2026 hours, handler `allocate-order`. Write an id as a fixed UUID where the test reads it back by value,
  as in an API answer, and as `UUID.randomUUID` where it only keeps one test's rows apart from another's in a shared
  database.
- Replace a collaborator with a function or a hand-written fake. Start from `Fixtures.unused`, `copy` the one
  function the request reaches, and record what was asked in a `Ref`
  ([api Fixtures](../tool/src/test/scala/replay/tool/api/Fixtures.scala#L23)).
- Test whatever speaks SQL, S3, a registry or a child JVM against the real thing in Testcontainers, or a real child
  process with a scripted main class. Share one container per suite and separate tests by data
  ([PostgresSuite.scala](../tool/src/test/scala/replay/tool/database/PostgresSuite.scala#L15)).
- Do not sleep to wait for something to happen. Poll with
  [Eventually.eventuallySeen](../tool/src/test/scala/replay/tool/Eventually.scala#L17), move time in the database
  ([expireLease](../tool/src/test/scala/replay/tool/queue/QueueSuite.scala#L58)), shorten a setting with `copy`, or
  use `TestControl` when exact timing is the subject
  ([EverySpec.scala](../tool/src/test/scala/replay/tool/worker/EverySpec.scala#L18)). A sleep inside a fake that
  stands for slow work is fine.
- Seed every `Random` with a literal and bound every wait with a timeout.
- Add a canary test for code that handles text which could hold a recorded value: put a `CANARY-...` marker in the
  input or the thrown message and assert it is absent from the answer, the stored row and the captured log lines
  ([ApiRoutesSpec.scala](../tool/src/test/scala/replay/tool/api/ApiRoutesSpec.scala#L131),
  [CapturedLogs.scala](../tool/src/test/scala/replay/tool/CapturedLogs.scala#L20)).
- When a package gains a spec for statements it writes itself, extend `PostgresSuite` or `QueueSuite` and add one
  line `<X>OnNewerSchemaSpec extends <X>Spec, NewerSchema` to
  [RollingDeploySpec.scala](../tool/src/test/scala/replay/tool/database/RollingDeploySpec.scala#L14).
  Why: it runs the suite on a schema where every table gained two columns.
- Never commit `.ignore`, `.only` or a skipped test. Make a test that takes minutes opt-in with `munitIgnore` and a
  system property that the build sets from a Gradle property (`-Pvolume` in `tool/build.gradle.kts`), give it a make
  target, and write the command in its scaladoc
  ([FinalizeVolumeSpec.scala](../tool/src/test/scala/replay/tool/report/FinalizeVolumeSpec.scala#L16)).

### A pure test

From [NextStepSpec.scala](../tool/src/test/scala/replay/tool/worker/NextStepSpec.scala#L8):

```scala
  private val nearlyRead = Held(solo = false, unread = Some(NextStep.RowGroupRuns - 1))
  private val farFromRead = Held(solo = false, unread = Some(NextStep.RowGroupRuns))
  ...

  private def next(held: Held*) = NextStep.of(jvmLost = false, backingOff = false, held.toList, hoursInFlight = 3)
  ...

  test("an instance claims its next hour when less than a row group of the hours it holds is unread"):
    assertEquals(next(nearlyRead), Claim)

  test("an instance waits while a row group or more of the hours it holds is unread"):
    assertEquals(next(farFromRead), Wait)
```

What makes it good:

- The two names are the two sides of the boundary, built from the production constant, so the test says the rule and
  cannot go stale.
- The helper hides the arguments that do not matter here.
- Each test is one sentence and one assertion on a whole value.
- The rule under test is a pure function, so no database or clock is needed.

### A test against Postgres

From [ClaimSpec.scala](../tool/src/test/scala/replay/tool/queue/ClaimSpec.scala#L35), complete:

```scala
  test("a claim makes the instance the holder of the hour and opens its first attempt"):
    val instance = UUID.randomUUID
    for
      _ <- replayOf("2026120800")
      claimed <- claimBy(queueOf(instance))
      row <- hourRow(claimed.attempt)
      attempts <- attemptRows(claimed.attempt)
    yield
      assertEquals(row, HourRow("running", None, Some(instance), attempt = 1, failedAttempts = 0, solo = false))
      assertEquals(attempts, List(AttemptRow(1, instance, cause = None, failure = None)))
```

What makes it good:

- The name states an outcome in the queue's own words.
- Arrange, act and assert are the lines of one `for`; the test returns the `IO`.
- `replayOf`, `queueOf`, `claimBy` and `hourRow` come from
  [QueueSuite](../tool/src/test/scala/replay/tool/queue/QueueSuite.scala#L20), so the body holds only what this test
  is about.
- It runs the real statement on a real Postgres and reads the rows back with a `SELECT` of its own.
- Each row is compared whole, as a case class, so a column that changes unasked fails the test.

## 5. Unit tests (web)

### Rules

- Write Vitest tests with the global `it`, flat at the top of the file, in arrange, act, assert blocks separated by
  blank lines. Use `describe` only for a shared subject or precondition.
- Name a test as a full lower-case sentence in domain words: subject first for logic ("a done replay names the hours
  that failed"), a verb with the page as the implied subject for pages ("says so when no replay matches the
  filters"). Never "should".
- Test a page by opening the whole app at a URL with
  [renderApp(path)](../web/src/test/renderApp.tsx#L25) over [fakeApi(routes)](../web/src/test/fakeApi.ts#L26), then
  assert what the reader sees, the `address()` and the requests in `sent`.
- Replace nothing but global `fetch` and browser APIs. No `vi.mock`, no mocked hook or query client.
- Find elements by role and accessible name (`getByRole`, `findByRole`, `within(region)`); fall back to `getByText`
  for plain text. Use `findBy*` to wait and `queryBy*` only for absence. Drive the page with the `user` of
  `renderApp`. No `fireEvent`, no container query, no test id.
- Take every API body from `contract/` through [sample(name)](../web/src/test/contract.ts#L11) and the helpers of
  [test/replays.ts](../web/src/test/replays.ts#L14) (`aReplay(status, changes)`, `hourCounts`, `totals`). Override
  only the fields the test is about.
- Simulate an API failure by replacing a route with `answer(status, { error: '<fixed word>' })` and assert the
  sentence in `role="alert"`
  ([ReplaysPage.test.tsx](../web/src/replays/ReplaysPage.test.tsx#L174)).
- Pass `now` into logic as a `Date` argument with a fixed instant. Do not fake timers.
- Test a logic module directly with plain values
  ([replayState.test.ts](../web/src/replays/replayState.test.ts#L4)).
- Rely on the setup for cleanup: mocks and stubbed globals are restored after every test
  ([vite.config.ts](../web/vite.config.ts#L35)), and the reader asks for reduced motion
  ([setup.ts](../web/src/test/setup.ts#L4)).

### A page test

From [ReplaysPage.test.tsx](../web/src/replays/ReplaysPage.test.tsx#L77), complete, with the helpers it uses from the
top of the file:

```tsx
const replaysCard = () => screen.getByRole('region', { name: 'Replays' });
const replayRows = () => within(replaysCard()).getAllByRole('row').slice(1);
const rowOf = (shortId: string) =>
  within(replaysCard()).findByRole('row', { name: new RegExp(shortId) });

it('keeps only the replays of a status tab and puts the status in the URL', async () => {
  fakeApi();
  const { user, address } = renderApp('/replays');

  await user.click(await screen.findByRole('link', { name: 'Failed 1' }));

  expect(address()).toBe('/replays?status=failed');
  expect(replayRows()).toHaveLength(1);
  expect(within(await rowOf('2b6d9e14')).getByText('No hour finished')).toBeVisible();
});
```

What makes it good:

- It opens the real app at a real address; router, query client and page are the production ones.
- The data is the `contract/` sample, the same file the Scala codecs are held to.
- It acts as a reader does, by role and name: the link "Failed 1".
- It asserts three things a reader can observe: the URL, the number of rows, the text of the row.
- Locators are small arrow helpers at the top of the file, not a page object.

## 6. End-to-end tests

- Put shared code in `e2e/src` as plain functions and constants (`tool1`/`tool2`, `until`, `ended`, `replayed`,
  the planted file); the one class is the HTTP client `ToolApi`. Keep locators as small arrow helpers at the top of
  the spec. No page-object class ([replay.spec.ts](../e2e/tests/pages/replay.spec.ts#L18)).
- Locate with `getByRole` and an accessible name, scoped to a named region, or `getByLabel` for a form field. Assert
  with `await expect(locator)...`. No CSS selector, no test id, no `waitForTimeout`
  ([replay.spec.ts](../e2e/tests/pages/replay.spec.ts#L22)).
- In `tests/pages`, import `test` and `expect` from [e2e/src/pages.ts](../e2e/src/pages.ts#L9). Why: its fixture
  keeps every JSON answer for the canary search. Elsewhere, import from `@playwright/test` and talk to the tool
  through `ToolApi`, which keeps its own answers.
- Never start the stack from a test. `globalSetup` builds it from nothing as project `replay-e2e` on `E2E_`-prefixed
  ports and `globalTeardown` removes it ([lifecycle.ts](../e2e/src/stack/lifecycle.ts#L19)). With `E2E_KEEP=1` the
  stack stays after the tests, to look at after a failure, and the next run with it starts on that stack. It never
  touches the playground.
- Keep the suite serial and unretried: `workers: 1`, `retries: 0`, `forbidOnly`
  ([playwright.config.ts](../e2e/playwright.config.ts#L15)). A test that fails once is a bug to fix.
- Wait for state with [until()](../e2e/src/until.ts#L9) or `ended()` under a named deadline; never sleep.
- Take expected numbers from the loader's planted file or from the API's own report; do not hard-code them
  ([stop-and-kill.spec.ts](../e2e/tests/api/stop-and-kill.spec.ts#L66)).
- Pick lanes by the instance a replay is started on: `tool1` has one lane, `tool2` eight
  ([tools.ts](../e2e/src/tools.ts#L4), [lanes.spec.ts](../e2e/tests/api/lanes.spec.ts#L8)).
- Make a replay that the tests of a spec share in `beforeAll`, and let no test depend on what another did to it: no
  serial mode ([replay.spec.ts](../e2e/tests/pages/replay.spec.ts#L11)). Restore in `afterEach` whatever a test
  breaks ([stop-and-kill.spec.ts](../e2e/tests/api/stop-and-kill.spec.ts#L42)).
- Put a test that inspects what the suite left behind in `tests/safety`. Why: that project is the teardown of
  `behaviour`, so it runs after it, also when a behaviour test failed
  ([recorded-values.spec.ts](../e2e/tests/safety/recorded-values.spec.ts#L26)). A run of a few specs leaves it out
  with `--no-deps`.
- Title a test as one sentence that states the guarantee, subject first, long if needed. Use `test.describe` only
  for a shared precondition.
- Put correctness in `e2e/tests`. Put a measurement in `e2e/bench` and a large-volume run in `e2e/volume`; each has
  its own config and is not part of `make test`. The bench writes its table between the `bench` markers of
  `docs/measurements.md` and asserts twice: the requirement's target, and that eight lanes replay faster without
  coverage than with it ([bench/lanes.spec.ts](../e2e/bench/lanes.spec.ts#L108)).

## 7. The shared contract samples

`contract/` holds one JSON sample per API body. Three readers are held to the same files: the Scala codecs, the zod
schemas of the pages, and the mock API of `npm --prefix web run dev:mock`. The end-to-end tests read the tool's
answers with the same zod schemas, so they are held to the samples through them.

When an API body changes:

1. Change the sample in `contract/`, or add one. A field with no value is left out, never `null`.
2. Change the Scala codec. Register a new file in
   [ContractSpec.samples](../tool/src/test/scala/replay/tool/api/ContractSpec.scala#L28): every sample must be read
   and written back unchanged, and every file in the folder must be listed.
3. Change the zod schema. Register a new file in
   [schemaOfSample](../web/src/api/contract.test.ts#L21): it fails for a sample without a schema, for a sample its
   schema cannot read, and for a field the schema drops.
4. Point at a new file from `docs/api.md`.
   [ApiDocumentSpec](../tool/src/test/scala/replay/tool/api/ApiDocumentSpec.scala#L16) fails until you do.
5. Nothing more for `e2e/`: `ToolApi` reads every answer with the zod schema of step 3 and takes its types from it.
   An end-to-end test that reads a field the schema lacks fails the type check.

Rules:

- Make a new field optional and let every reader ignore fields it does not know.
- Build route tests and page tests from the samples, not from object literals
  ([ApiRoutesSpec.scala](../tool/src/test/scala/replay/tool/api/ApiRoutesSpec.scala#L41)).
- Name a sample after its resource, then its state or its role, as the files there are named: `replay.done.json`,
  `replays.start.request.json`, `error.not-found.json`.

## 8. Documentation style

- Write plain declarative sentences in the domain's words. No marketing tone, no emoji.
- Say what a thing does and why it is so; give the rejected alternative when there was one (`docs/architecture.md`
  section 2, "Stack and why").
- Use a table for anything with more than two columns of facts: settings, endpoints, modules, tests.
- Wrap prose at 120 columns. A table row stays on one line.
- Refer to code by name in backticks (`RollingDeploySpec`, `REPLAY_LANES`) and to another document by path and
  section.
- Keep each document to its job. What each holds and who reads it is listed once, in
  [docs/README.md](README.md); a new document is added there. What keeps a document in step with the code:

  | Document | Kept in step by |
  |---|---|
  | `docs/api.md` | `ApiDocumentSpec`: every sample in `contract/` and every error word |
  | `docs/settings.md` | hand, with `SettingsSpec` holding defaults and limits |
  | `docs/adapter.md` | hand, with `make test-kit-consumers` building the Gradle dependency lines of step 1 |
  | `docs/measurements.md` | `make bench` rewrites the table between the markers; never edit that table by hand |
  | every other document | hand |

- Describe what exists. When behaviour goes, its text goes with it: no dated note and no history. A plan for later
  is said once, where it belongs (`docs/architecture.md` section 17). What the tool does not do, and a deployment
  has to supply, is said in `docs/architecture.md` section 14, "What the tool leaves to its deployment".
- Draw a diagram as Mermaid in a fenced `mermaid` block, from the code, with one line under it that says what to
  notice. Change it with the code it shows.
- In code, comment the why. A scaladoc or JSDoc is one or two sentences in the present tense.

## 9. What we do not do

- No recorded value, and no exception message, in a log, an error, the database or the report.
- No edit to an existing migration; no rename, drop or type change of a column; no new fixed word written in the
  release that first reads it.
- No write to the bucket outside `mock-data`.
- No dependency of `tool` on `engine` or `adapter-api`, which the build check `noEngineInTool` refuses; no
  cats-effect outside `tool`.
- No JSON library in `kit`, and no Scala 3 syntax in `kit/` or the sample handlers.
- No trait with a single implementation, no persistence layer, no `Impl`/`Service`/`Manager`/`Repository` names.
- No `SELECT *`, no bare `.start`, no `unsafeRun*` in production code.
- No lanes in a request or on a form. The report gives no verdict on a replay: the tool reports and the developer
  decides.
- No mocking library in Scala; no `vi.mock`, `fireEvent` or test id in web tests; no page-object class in Playwright.
- No sleep to wait for something in a test, no retry, no `.only`, no skipped test.
- No `any`, no non-null `!`, no `eslint-disable`, no `@ts-ignore`, no TypeScript `enum`, no default export outside
  config and Playwright setup files.
- No `fetch` outside `api/http.ts`, no hand-written type for an API body in `web/`, no global store.
- No colour literal outside `tokens.css`; no Motion import outside `web/src/design/motion.tsx` and `App.tsx`.
- No spinner and no blank area while loading.
- No commit or push that was not asked for.
